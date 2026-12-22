package com.eumeter.eusync.core

import com.eumeter.common.CarryLent
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * EUREFERENCES' PDFs ONE AT A TIME (docs/EUREFERENCES.md "What eusync must do"): what the computer lends is kept with
 * the record in pieces, and a phone gets the pieces of what it wants and of nothing else. This is eureferences' own
 * stand-in for eusync (`PdfPhoneTest.Carrier`) done by the real pass: the computer's list read with eu-common's
 * `CarryLent`, the phone's want list in the lines its door answers. All files made up.
 */
class RefsPassTest {
    @get:Rule val tmp = TemporaryFolder()
    private val small = "a".repeat(32); private val large = "b".repeat(32); private val third = "c".repeat(32)
    private val smallBytes = ByteArray(40_000) { (it % 97).toByte() }
    private val largeBytes = ByteArray(1_200_000) { (it % 251).toByte() }
    private val thirdBytes = ByteArray(700_000) { (it % 13).toByte() }

    private inner class Device(name: String, val remote: File) {
        val carry: File = tmp.newFolder(name); val kept = FileTree(tmp.newFolder("$name-kept")); val state = HashMap<String, FileState>()
        val tree = CarryFolderTree(carry)
        var want = ""
        var up = 0; var down = 0; var deleted = 0
        fun run(budget: Long = 60_000, giveWay: () -> Boolean = { false }): RefsPass.Outcome {
            val real = FolderEndpoint(remote)
            val counted = object : Endpoint by real {
                override fun download(ref: String) = real.download(ref).also { down += it.size }
                override fun uploadNew(dirRef: String, name: String, bytes: ByteArray) = real.uploadNew(dirRef, name, bytes).also { up += bytes.size }
                override fun uploadUpdate(ref: String, bytes: ByteArray) = real.uploadUpdate(ref, bytes).also { up += bytes.size }
                override fun delete(ref: String) { deleted++; real.delete(ref) }
            }
            return RefsPass.run(tree, RefsPass.parseWant(want), kept, counted, state, budget, giveWay = giveWay).also { o -> o.books.pass.error?.let { throw it } }
        }
        fun pieces(hash: String): List<File> = File(carry, "files").listFiles { f -> f.name.startsWith("$hash.") }.orEmpty().sortedBy { it.name }
    }

    /** A computer that lends three PDFs, already sent; and the folder they are kept in. */
    private fun lending(): Pair<Device, File> {
        val remote = tmp.newFolder("remote"); val c = Device("computer", remote)
        val lib = tmp.newFolder("papers")
        val files = listOf(small to smallBytes, large to largeBytes, third to thirdBytes).map { (h, b) -> h to File(lib, "$h.pdf").apply { writeBytes(b) } }
        CarryLent.write(c.carry, files.map { (h, f) -> CarryLent.Lent("files/$h", f.length(), f) })
        assertTrue(RefsPass.waiting(c.tree, c.state))
        val o = c.run()
        assertFalse(o.failed); assertFalse(RefsPass.waiting(c.tree, c.state))
        assertEquals("1 + 3 + 2 pieces", 6, File(remote, "eusuite/eureferences/files").list()!!.size)
        assertEquals("eureferences: your PDFs kept with your record, to be fetched one at a time", RefsPass.note(o))
        assertEquals("no piece is written into the computer's own folder", null, File(c.carry, "files").list()?.size)
        return c to remote
    }

    @Test fun nothingComesByItself() {
        val (c, remote) = lending(); val p = Device("phone", remote)
        val o = p.run()
        assertEquals(0, p.down); assertNull(RefsPass.note(o)); assertFalse(o.more)
        assertEquals("nothing under files/ on the phone", null, File(p.carry, "files").list()?.size)
        assertEquals("and nothing kept for later in eusync's own folder", emptySet<String>(), p.kept.files())
        // the computer, a second time: nothing travels
        c.up = 0; c.run(); assertEquals(0, c.up)
    }

    @Test fun oneWantedFileComesAloneAndWhole() {
        val (c, remote) = lending(); val p = Device("phone", remote)
        p.want = "files/$large\t${largeBytes.size}\n"
        assertTrue(RefsPass.lacking(p.tree.statAll()!!.keys, RefsPass.parseWant(p.want)))
        val o = p.run()
        assertEquals(listOf("$large.00000", "$large.00001", "$large.00002"), File(p.carry, "files").list()!!.sorted())
        assertArrayEquals(largeBytes, p.pieces(large).map { it.readBytes() }.reduce { x, y -> x + y })
        assertEquals("1 PDF brought for eureferences (1.1 MB)", RefsPass.note(o))
        assertFalse(RefsPass.lacking(p.tree.statAll()!!.keys, RefsPass.parseWant(p.want)))
        // a piece whose size already stands there is not brought again, and nothing is sent back
        p.down = 0; p.up = 0; val again = p.run()
        assertEquals(0, p.down); assertEquals(0, p.up); assertNull(RefsPass.note(again))
        // a second one, without the first being touched
        p.want += "files/$small\t${smallBytes.size}\n"
        val second = p.run()
        assertEquals(smallBytes.size, p.down)
        assertEquals("1 PDF brought for eureferences (39 KB)", RefsPass.note(second))
        assertEquals(4, File(p.carry, "files").list()!!.size)
        c.up = 0; c.down = 0; c.run(); assertEquals("the computer takes none of it back", 0, c.up + c.down)
    }

    @Test fun whatThePhoneDeletesIsNeitherBroughtAgainNorTakenAway() {
        val (c, remote) = lending(); val p = Device("phone", remote)
        p.want = "files/$large\t${largeBytes.size}\n"; p.run()
        // eureferences put the PDF together: the pieces go and it is no longer wanted
        p.pieces(large).forEach { it.delete() }; p.want = ""
        p.down = 0; p.up = 0; p.deleted = 0
        repeat(2) { p.run() }
        assertEquals(0, p.down); assertEquals(0, p.up); assertEquals("nothing is deleted in the folder", 0, p.deleted)
        assertEquals(6, File(remote, "eusuite/eureferences/files").list()!!.size)
        c.run(); assertEquals(6, CarryLent.list(c.carry).size)
        // let go, and asked for again: it comes again
        p.want = "files/$large\t${largeBytes.size}\n"
        val o = p.run()
        assertArrayEquals(largeBytes, p.pieces(large).map { it.readBytes() }.reduce { x, y -> x + y })
        assertEquals(1, o.whole.size)
    }

    @Test fun aFileNoLongerLentComesEmptySoTheAppCanSaySo() {
        val (c, remote) = lending(); val p = Device("phone", remote)
        CarryLent.write(c.carry, CarryLent.read(c.carry).map { if (it.path == "files/$third") it.copy(hollow = true) else it })
        c.run()
        assertTrue(File(remote, "eusuite/eureferences/files").listFiles { f -> f.name.startsWith(third) }!!.all { it.length() == 0L })
        p.want = "files/$third\t${thirdBytes.size}\n"
        p.run()
        assertEquals(2, p.pieces(third).size); assertTrue(p.pieces(third).all { it.length() == 0L })
    }

    /** The record never waits for a library: asked before every piece, it stops where it is and goes on later. */
    @Test fun aLongFileGivesWayAndGoesOn() {
        val (_, remote) = lending(); val p = Device("phone", remote)
        p.want = "files/$large\t${largeBytes.size}\n"
        var asked = 0
        val first = p.run(giveWay = { ++asked > 1 })
        assertTrue(first.more); assertFalse(first.failed); assertTrue(first.whole.isEmpty())
        assertEquals(1, p.pieces(large).size)
        assertEquals("eureferences: part of your PDFs carried; the next run carries on", RefsPass.note(first))
        assertTrue(RefsPass.lacking(p.tree.statAll()!!.keys, RefsPass.parseWant(p.want)))
        val second = p.run()
        assertEquals(mapOf("files/$large" to largeBytes.size.toLong()), second.whole)
        assertTrue("what came is not fetched again", p.down <= largeBytes.size)
    }

    @Test fun aDeviceWithoutEureferencesTakesNothingAndTheFamilysPassLeavesItAlone() {
        val (_, remote) = lending()
        val o = RefsPass.run(null, emptyMap(), FileTree(tmp.newFolder("else")), FolderEndpoint(remote), HashMap())
        assertFalse(o.failed); assertNull(RefsPass.note(o))
        // the family's hourly pass on a phone: not one piece into eusync's keeping for apps that are not here
        val kept = FileTree(tmp.newFolder("kept")); var down = 0
        val real = FolderEndpoint(remote)
        val counted = object : Endpoint by real { override fun download(ref: String) = real.download(ref).also { down += it.size } }
        SuitePass(SuiteTree(emptyMap(), kept), counted, leaveOut = { BooksPass.leftOutOfSuite(it) || RefsPass.leftOutOfSuite(it) }).run(HashMap())
        assertEquals(0, down); assertEquals(emptySet<String>(), kept.files())
        assertEquals(mapOf("files/x" to 5L), RefsPass.parseWant("files/x\t5\nnot a line\nelsewhere/y\t3\nfiles/z\t0\n"))
        assertEquals(CheapLook.REFERENCES, CheapLook.partOf("eusuite/eureferences/files/$small.00000"))
    }

    /** A folder as the remote side. */
    private class FolderEndpoint(private val root: File) : Endpoint {
        override val rootRef = ""
        private fun f(ref: String) = if (ref.isEmpty()) root else File(root, ref)
        private fun ref(d: String, n: String) = if (d.isEmpty()) n else "$d/$n"
        override fun list(dirRef: String) = f(dirRef).listFiles().orEmpty().map { Endpoint.Entry(ref(dirRef, it.name), it.name, it.isDirectory, if (it.isDirectory) null else Digest.md5(it.readBytes()), it.length()) }
        override fun download(ref: String) = f(ref).readBytes()
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> { f(ref(dirRef, name)).writeBytes(bytes); return ref(dirRef, name) to Digest.md5(bytes) }
        override fun uploadUpdate(ref: String, bytes: ByteArray): String? { f(ref).writeBytes(bytes); return Digest.md5(bytes) }
        override fun createDir(parentRef: String, name: String) = ref(parentRef, name).also { f(it).mkdirs() }
        override fun delete(ref: String) { f(ref).delete() }
    }
}
