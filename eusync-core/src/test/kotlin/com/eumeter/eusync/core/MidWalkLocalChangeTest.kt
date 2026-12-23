package com.eumeter.eusync.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * A file written here WHILE a walk is under way. The local side is listed
 * once at the start of the walk; what the walk then does to a file must not
 * rest on that listing when the file has moved since: a pull would replace
 * the newer text, a delete would remove it, and nothing would be kept.
 */
class MidWalkLocalChangeTest {

    private class MemEndpoint : Endpoint {
        val files = mutableMapOf<String, ByteArray>()
        override val rootRef = "mem:"
        private fun pathOf(ref: String) = ref.removePrefix("mem:").trimStart('/')
        override fun list(dirRef: String): List<Endpoint.Entry> {
            val dir = pathOf(dirRef)
            return files.keys.filter { dir.isEmpty() && !it.contains('/') }
                .map { Endpoint.Entry("mem:$it", it, false, Digest.md5(files.getValue(it))) }
        }
        override fun download(ref: String): ByteArray = files.getValue(pathOf(ref))
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> {
            files[name] = bytes
            return "mem:$name" to Digest.md5(bytes)
        }
        override fun uploadUpdate(ref: String, bytes: ByteArray): String? {
            files[pathOf(ref)] = bytes
            return Digest.md5(bytes)
        }
        override fun createDir(parentRef: String, name: String): String = "mem:$name"
        override fun delete(ref: String) { files.remove(pathOf(ref)) }
    }

    private lateinit var dir: File
    private val remote = MemEndpoint()
    private val state = mutableMapOf<String, FileState>()

    @Before fun setUp() { dir = Files.createTempDirectory("eusync-midwalk").toFile() }
    @After fun tearDown() { dir.deleteRecursively() }

    private fun text(name: String) = File(dir, name).takeIf { it.isFile }?.readText()
    private fun everyTextHere() = dir.listFiles()!!.filter { it.isFile }.map { it.readText() }.toSet()

    /** A walk during which [edit] happens right after the local side was listed. */
    private fun walkWith(edit: () -> Unit): MirrorSync.Result {
        val tree = FileTree(dir)
        // The walk asks for the stats for the listing it works from (its
        // "did anything move" signature is only taken when it was handed one
        // to compare). The edit lands right after: listed as it was, changed
        // before it is reached.
        var asked = 0
        val editing = object : LocalTree by tree {
            override fun statAll(): Map<String, String>? = tree.statAll().also {
                if (++asked == 1) edit()
            }
        }
        return MirrorSync(editing, remote).sync(state).also { check(asked >= 1) { "the walk listed $asked times" } }
    }
    private fun walk() = MirrorSync(FileTree(dir), remote).sync(state)
    /** A file as it stood well before the walk: its size and time are believed (StatTrust), which is the case these
     *  tests are about. One written in the very tick of the walk's look is read instead, and its edit is seen there. */
    private fun old(name: String, text: String) = File(dir, name).apply { writeText(text); setLastModified(System.currentTimeMillis() - 10_000) }

    @Test fun `a file edited here during the walk is not replaced by the pull`() {
        old("plan.txt", "v1")
        walk()
        remote.files["plan.txt"] = "written on the other device".toByteArray()

        walkWith { File(dir, "plan.txt").writeText("written here, a moment ago") }
        assertEquals("written here, a moment ago", text("plan.txt"))

        // The next walk sees both sides changed: both texts are kept.
        val next = walk()
        assertEquals(1, next.conflicts)
        assertEquals(setOf("written here, a moment ago", "written on the other device"), everyTextHere())
    }

    @Test fun `a file edited here during the walk is not deleted because the folder's copy went`() {
        old("plan.txt", "v1")
        walk()
        remote.files.remove("plan.txt")

        walkWith { File(dir, "plan.txt").writeText("written here, a moment ago") }
        assertEquals("written here, a moment ago", text("plan.txt"))

        walk()
        assertEquals("written here, a moment ago", text("plan.txt"))
        assertEquals("written here, a moment ago", String(remote.files.getValue("plan.txt")))
    }

    @Test fun `a file made here during the walk is not replaced by one of the same name arriving`() {
        File(dir, "other.txt").writeText("x")
        walk()
        remote.files["plan.txt"] = "made on the other device".toByteArray()

        walkWith { File(dir, "plan.txt").writeText("made here") }
        assertEquals("made here", text("plan.txt"))

        walk()
        assertTrue(everyTextHere().containsAll(setOf("made here", "made on the other device")))
    }

    @Test fun `nothing written during the walk - pulls and deletes go through as before`() {
        old("plan.txt", "v1")
        File(dir, "old.txt").writeText("old")
        walk()
        remote.files["plan.txt"] = "v2".toByteArray()
        remote.files.remove("old.txt")
        remote.files["new.txt"] = "new".toByteArray()
        val r = walkWith { }
        assertEquals("v2", text("plan.txt"))
        assertEquals(null, text("old.txt"))
        assertEquals("new", text("new.txt"))
        assertEquals(2, r.pulled)
        assertEquals(1, r.deleted)
    }

    @Test fun `what a killed write left behind is never sent as a file`() {
        old("plan.txt", "v1")
        File(dir, "plan.txt.part").writeText("v")          // a write cut short
        File(dir, ".notes.json.part").writeText("{")       // SafeFile's
        walk()
        assertEquals(setOf("plan.txt"), remote.files.keys)

        // …and one already in the folder (sent by an older eusync) is not brought here
        remote.files["old.json.part"] = "x".toByteArray()
        walk()
        assertEquals(null, text("old.json.part"))
        assertEquals("v", text("plan.txt.part"))
        assertEquals("v1", text("plan.txt"))
    }
}
