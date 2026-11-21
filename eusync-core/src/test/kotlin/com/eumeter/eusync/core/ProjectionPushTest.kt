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
 * Generated cabinet projections are PULL-ONLY.
 *
 * `cabinets/…/<note>.md` is a picture of rows that already cross in
 * data.json and the journals (FILING_CABINET_SPEC §4 — the switch from
 * Obsidian is one-way; nothing is read back from a .md). Each device
 * renders its own, so pushing them sends every byte twice and lets two
 * renderings of identical data overwrite each other forever — a phone that
 * only ever RECEIVED an imported cabinet spent hours "pushing" all of it.
 *
 * The user's own files sitting in the same folders are NOT projections and
 * must keep syncing normally.
 */
class ProjectionPushTest {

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
        localDir = Files.createTempDirectory("eusync-projection-test").toFile()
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

    @Test fun `a locally rendered projection is never pushed`() {
        writeLocal("cabinets/Vault/Projects/plan.md", "rendered here")
        val r = sync()
        assertEquals("nothing pushed", emptyList<String>(), r.pushedPaths)
        assertFalse("and nothing reached the remote", remote.files.containsKey("cabinets/Vault/Projects/plan.md"))
    }

    @Test fun `a projection is still PULLED — the folder is the readable copy`() {
        remote.files["cabinets/Vault/Projects/plan.md"] = "rendered there".toByteArray()
        val r = sync()
        assertEquals(listOf("cabinets/Vault/Projects/plan.md"), r.pulledPaths)
        assertEquals(
            "rendered there",
            File(localDir, "cabinets/Vault/Projects/plan.md").readText(),
        )
    }

    @Test fun `two renderings of the same note never fight`() {
        // Both devices drew the same rows slightly differently — a different
        // local timezone in the frontmatter, say. Neither should push.
        remote.files["cabinets/Vault/note.md"] = "updated: 10:00 +01\ntext".toByteArray()
        writeLocal("cabinets/Vault/note.md", "updated: 09:00 +00\ntext")
        val r = sync()
        assertEquals("no push", emptyList<String>(), r.pushedPaths)
        assertEquals("and no conflict copy for a picture", emptyList<String>(), r.conflictPaths)
        assertEquals(
            "the remote copy is left exactly as it was",
            "updated: 10:00 +01\ntext",
            String(remote.files.getValue("cabinets/Vault/note.md")),
        )
    }

    @Test fun `a settled projection stays settled across runs`() {
        remote.files["cabinets/Vault/note.md"] = "theirs".toByteArray()
        writeLocal("cabinets/Vault/note.md", "mine")
        sync()
        val second = sync()
        assertEquals(emptyList<String>(), second.pushedPaths)
        assertEquals(emptyList<String>(), second.conflictPaths)
    }

    /** Home notes moved to home/ (2026-11-20): never pushed, still pulled. */
    @Test fun `a home note under home is pull-only like a cabinet note`() {
        writeLocal("home/groceries.md", "rendered here")
        writeLocal("rooms/Gym/home/warmup.md", "rendered here")
        writeLocal("home/Unsorted/later.md", "rendered here")
        remote.files["home/plan.md"] = "rendered there".toByteArray()
        val r = sync()
        assertEquals("nothing pushed", emptyList<String>(), r.pushedPaths)
        assertFalse(remote.files.containsKey("home/groceries.md"))
        assertEquals(listOf("home/plan.md"), r.pulledPaths)
    }

    /** Mid-migration, the far side already holding the new copies (another device rendered them there): neither
     *  pushed, no conflict, and the old one's removal (the phone's clean-up) travels as a deletion. */
    @Test fun `old and new copies coexist then the old one goes`() {
        for (p in listOf("groceries.md", "Work/plan.md")) {
            remote.files["cabinets/$p"] = "old place".toByteArray()
            remote.files["home/$p"] = "new place".toByteArray()
            writeLocal("cabinets/$p", "old place")
            writeLocal("home/$p", "new place")
        }
        val first = sync()
        assertEquals(emptyList<String>(), first.pushedPaths)
        assertEquals(emptyList<String>(), first.conflictPaths)
        File(localDir, "cabinets/groceries.md").delete()
        File(localDir, "cabinets/Work/plan.md").delete()
        sync()
        assertFalse("the clean-up's deletion reached the remote", remote.files.containsKey("cabinets/groceries.md"))
        assertFalse(remote.files.containsKey("cabinets/Work/plan.md"))
        assertTrue(File(localDir, "home/groceries.md").exists() && File(localDir, "home/Work/plan.md").exists())
    }

    /**
     * TWO SIDES, ONE COPY EACH (2026-11-21). This device moved its copy to
     * home/ and removed the old one — but renderings are never pushed, so
     * the far side has no home/ copy: the old place is its ONLY copy of the
     * note. The deletion must not travel, and must not come back either.
     */
    @Test fun `an old copy is never deleted from a side that has no new copy`() {
        remote.files["cabinets/Work/plan.md"] = "old place".toByteArray()
        writeLocal("cabinets/Work/plan.md", "old place")
        sync()
        writeLocal("home/Work/plan.md", "new place")
        File(localDir, "cabinets/Work/plan.md").delete()
        val r = sync()
        assertTrue("the far side keeps its only copy", remote.files.containsKey("cabinets/Work/plan.md"))
        assertEquals(emptyList<String>(), r.deletedPaths)
        assertFalse("and it is not pulled back here", File(localDir, "cabinets/Work/plan.md").exists())
        // once a home/ copy is on the far side, the old one may go there too
        remote.files["home/Work/plan.md"] = "new place".toByteArray()
        sync()
        assertFalse(remote.files.containsKey("cabinets/Work/plan.md"))
        assertTrue(remote.files.containsKey("home/Work/plan.md"))
    }

    /** A local folder that cannot be listed is not a folder whose files were deleted: the walk stops, nothing goes. */
    @Test fun `a failed local listing deletes nothing anywhere`() {
        for (p in listOf("home/Work/plan.md", "home/Work/scan.pdf", "data.json")) {
            remote.files[p] = "x".toByteArray()
            writeLocal(p, "x")
        }
        sync()
        val work = File(localDir, "home/Work")
        assertTrue(work.setReadable(false) && work.setExecutable(false))
        try {
            if (work.listFiles() != null) return // running as root: the fault cannot be staged here
            val failed = runCatching { sync() }
            assertTrue("the run stops", failed.isFailure)
            assertTrue(remote.files.containsKey("home/Work/plan.md"))
            assertTrue("the person's own file stays on the far side", remote.files.containsKey("home/Work/scan.pdf"))
        } finally {
            work.setReadable(true); work.setExecutable(true)
        }
        sync()
        assertTrue(remote.files.containsKey("home/Work/scan.pdf"))
    }

    /** A listing that comes back SHORT without saying so (a SAF provider's partial answer): the second look before
     *  a deletion travels finds the file still here. */
    @Test fun `a short listing does not delete the far copy`() {
        writeLocal("home/Work/scan.pdf", "mine")
        writeLocal("data.json", "{}")
        sync()
        assertTrue(remote.files.containsKey("home/Work/scan.pdf"))
        val inner = FileTree(localDir)
        val short = object : LocalTree by inner {
            override fun files(): Set<String> = inner.files() - "home/Work/scan.pdf"
            override fun listedFiles(): Set<String>? = files()
            override fun statAll(): Map<String, String>? = inner.statAll()?.minus("home/Work/scan.pdf")
        }
        val r = MirrorSync(short, remote).sync(state)
        assertEquals(emptyList<String>(), r.deletedPaths)
        assertTrue(remote.files.containsKey("home/Work/scan.pdf"))
        assertTrue(File(localDir, "home/Work/scan.pdf").exists())
    }

    @Test fun `the user's own files in a cabinet still sync both ways`() {
        // An import copies attachments in beside the notes. Those are real
        // files nobody regenerates, and they must behave normally.
        writeLocal("cabinets/Vault/diagram.png", "binary-ish")
        remote.files["cabinets/Vault/scan.pdf"] = "also binary".toByteArray()
        val r = sync()
        assertTrue("the attachment is pushed", "cabinets/Vault/diagram.png" in r.pushedPaths)
        assertTrue("and theirs is pulled", "cabinets/Vault/scan.pdf" in r.pulledPaths)
    }

    @Test fun `notes outside a cabinet are not projections`() {
        // quick-notes/ and standing-notes/ are not cabinet paths.
        writeLocal("quick-notes/today.md", "mine")
        val r = sync()
        assertTrue("still pushed", "quick-notes/today.md" in r.pushedPaths)
    }

    @Test fun `the record itself is untouched by this rule`() {
        writeLocal("data.json", """{"metrics":[]}""")
        writeLocal("journal/w1.jsonl", "{}\n")
        val r = sync()
        assertTrue("data.json still pushes", "data.json" in r.pushedPaths)
        assertTrue("journals still push", "journal/w1.jsonl" in r.pushedPaths)
    }
}
