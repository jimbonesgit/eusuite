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
    /** Made-up bytes that begin as a PDF does: only a PDF is lent, and only under what names its content (CarryLent.From.Pdfs). */
    private fun paper(size: Int, turn: Int) = "%PDF-1.4\n".toByteArray().let { h -> h + ByteArray(size - h.size) { (it % turn).toByte() } }
    private fun name(b: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(b).take(16).joinToString("") { "%02x".format(it) }
    private val smallBytes = paper(40_000, 97); private val largeBytes = paper(1_200_000, 251); private val thirdBytes = paper(700_000, 13)
    private val small = name(smallBytes); private val large = name(largeBytes); private val third = name(thirdBytes)
    private val from = CarryLent.From.Pdfs

    private inner class Device(name: String, val remote: File) {
        val carry: File = tmp.newFolder(name); val kept = FileTree(tmp.newFolder("$name-kept")); val state = HashMap<String, FileState>()
        val tree = CarryFolderTree(carry, from)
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
        CarryLent.write(c.carry, files.map { (h, f) -> CarryLent.Lent("files/$h", f.length(), f) }, from)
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
        c.run(); assertEquals(6, CarryLent.list(c.carry, from).size)
        // let go, and asked for again: it comes again
        p.want = "files/$large\t${largeBytes.size}\n"
        val o = p.run()
        assertArrayEquals(largeBytes, p.pieces(large).map { it.readBytes() }.reduce { x, y -> x + y })
        assertEquals(1, o.whole.size)
    }

    @Test fun aFileNoLongerLentComesEmptySoTheAppCanSaySo() {
        val (c, remote) = lending(); val p = Device("phone", remote)
        CarryLent.write(c.carry, CarryLent.read(c.carry).map { if (it.path == "files/$third") it.copy(hollow = true) else it }, from)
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

    /**
     * THE LIBRARY ITSELF (docs/EUREFERENCES.md "The same library on every device"): each device's lines in a file of
     * its own go both ways with no piece asked for, no file has two writers, and the history says how many works the
     * lines brought are about. The lines are made up in the form eureferences writes.
     */
    @Test fun theLibrarysLinesGoBothWaysAndTheHistoryCountsTheWorks() {
        val (c, remote) = lending(); val p = Device("phone", remote)
        fun line(row: String, at: Int, by: String) = """{"uid":"$row","at":$at,"by":"$by","data":{"set":{"c/title":"Salt $at"}}}""" + "\n"
        val mine = File(c.carry, "log/comp.00001.jsonl").apply { parentFile.mkdirs(); writeText(line("w/salt", 1, "comp") + line("w/tides", 2, "comp") + line("d/f-1", 3, "comp")) }
        assertTrue(RefsPass.waiting(c.tree, c.state))
        val sent = c.run(); assertEquals("eureferences: what you changed in your library sent", RefsPass.note(sent)); assertTrue(sent.libraryOut); assertFalse(RefsPass.waiting(c.tree, c.state))
        // the phone wants no PDF and still gets the lines; no piece comes with them
        val got = p.run()
        assertEquals("2 works changed for eureferences", RefsPass.note(got)); assertEquals(mine.readText(), File(p.carry, "log/comp.00001.jsonl").readText())
        assertEquals(null, File(p.carry, "files").list()?.size)
        // the phone's own file goes the other way, and the computer's grows: only what is new is counted
        File(p.carry, "log/phone.00001.jsonl").writeText(line("w/salt", 4, "phone"))
        mine.appendText(line("w/salt", 5, "comp") + line("w/a \\\"quoted\\\" name", 6, "comp"))
        p.run(); c.up = 0; val back = c.run()
        assertEquals("1 work changed for eureferences", RefsPass.note(back)); assertTrue("its own lines went too", c.up > 0)
        assertEquals("2 works changed for eureferences", RefsPass.note(p.run()))
        assertEquals("a file has one writer: the computer's is as the computer wrote it", mine.readText(), File(remote, "eusuite/eureferences/log/comp.00001.jsonl").readText())
        // folders or tags alone
        mine.appendText(line("g/wet", 7, "comp")); c.run(); assertEquals("eureferences: changes to your folders, tags or notes brought", RefsPass.note(p.run()))
        // a device's own row (how far it has read the others) travels and is no news in the history
        mine.appendText("""{"uid":"dev/comp","at":8,"by":"comp","data":{"set":{"name":"Computer","saw/phone":4}}}""" + "\n")
        assertNull(RefsPass.note(c.run())); assertNull(RefsPass.note(p.run())); assertEquals(mine.readText(), File(p.carry, "log/comp.00001.jsonl").readText())
        // nothing new: nothing travels and nothing is said
        c.up = 0; c.down = 0; p.down = 0; assertNull(RefsPass.note(c.run())); assertNull(RefsPass.note(p.run())); assertEquals(0, c.up + c.down + p.down)
        assertEquals(CheapLook.REFERENCES, CheapLook.partOf("eusuite/eureferences/log/comp.00001.jsonl"))
    }

    /**
     * The whole way with eureferences' own code on both ends (its `Shelf` and `LibrarySync`), and this pass between
     * them: what one changes is on the other, both ways, a field changed on both is shown on both, and a quiet round
     * moves nothing. Made-up works.
     */
    @Test fun twoLibrariesOfEureferencesBecomeOneThroughThePass() {
        val remote = tmp.newFolder("remote"); val c = Device("computer", remote); val p = Device("phone", remote)
        class Lib(name: String, d: Device) {
            val home: File = tmp.newFolder("$name-library"); var time = 1_800_000_000_000L
            val shelf = com.eumeter.eureferences.Shelf(home) { f, t -> f.writeText(t) }
            val sync = com.eumeter.eureferences.LibrarySync(shelf, home, d.carry, { f, t -> f.parentFile.mkdirs(); f.writeText(t) }, name, { "2026-12-22T10:00:00Z" }, { time })
            fun step(): com.eumeter.eureferences.LibrarySync.News? { time += 1000; return sync.step() }
            /** The one work a file called [key]. Its id is its own, made by chance when it came (docs/EUREFERENCES.md "What a work is"), and the same on every device. */
            fun work(key: String) = shelf.all().single { it.work.key == key }
            fun title(key: String) = work(key).work.title
            fun edit(key: String, k: String, v: Any?) { shelf.keepCsl(work(key).id, work(key).csl + (k to v), "2026-12-22T10:00:00Z"); time += 1000; sync.note() }
        }
        fun work(id: String, title: String) = mapOf<String, Any?>("id" to id, "type" to "article-journal", "title" to title, "author" to listOf(mapOf("family" to "Berg", "given" to "Ada")))
        val a = Lib("Computer", c); val b = Lib("Phone", p)
        a.shelf.bringIn((1..40).map { work("w$it", "Work $it") }, "2026-12-01T10:00:00Z")
        a.step(); assertTrue(RefsPass.waiting(c.tree, c.state))
        assertEquals("eureferences: what you changed in your library sent", RefsPass.note(c.run()))
        assertEquals("40 works changed for eureferences", RefsPass.note(p.run()))
        assertTrue(b.step()!!.lines.joinToString(), b.shelf.all().size == 40)
        assertEquals("every work under its own id on both", a.shelf.all().associate { it.id to it.work.title }, b.shelf.all().associate { it.id to it.work.title })
        // the phone says it has them, and adds a work, a tag and a page; the computer changes another field of the same work
        b.shelf.bringIn(listOf(work("silt", "Silt")), "2026-12-02T10:00:00Z"); b.edit("w7", "page", "45-67"); a.edit("w7", "volume", "12")
        b.step(); a.step()
        repeat(2) { p.run(); c.run(); a.step(); b.step(); c.run(); p.run(); b.step(); a.step() }
        assertEquals(41, a.shelf.all().size); assertEquals("Silt", a.title("silt"))
        for (l in listOf(a, b)) { assertEquals("45-67", l.work("w7").csl["page"]); assertEquals("12", l.work("w7").csl["volume"]) }
        assertEquals(0, a.sync.devices().single().waiting); assertEquals("Phone", a.sync.devices().single().name); assertEquals(0, b.sync.devices().single().waiting)
        // the same field on both before either heard: one stands on both, the other is shown on both
        a.edit("w9", "title", "Work nine, on the computer"); b.edit("w9", "title", "Work nine, on the phone")
        repeat(2) { c.run(); p.run(); a.step(); b.step() }
        assertEquals(a.title("w9"), b.title("w9")); assertEquals(1, a.sync.conflicts().size); assertEquals(1, b.sync.conflicts().size)
        a.sync.settle(a.sync.conflicts().single(), false)
        repeat(3) { c.run(); p.run(); a.step(); b.step() }
        assertTrue(a.sync.conflicts().isEmpty() && b.sync.conflicts().isEmpty()); assertEquals(a.title("w9"), b.title("w9"))
        // quiet: nothing waits, nothing travels, nothing is said
        assertFalse(RefsPass.waiting(c.tree, c.state)); assertFalse(RefsPass.waiting(p.tree, p.state))
        c.up = 0; c.down = 0; p.up = 0; p.down = 0; assertNull(RefsPass.note(c.run())); assertNull(RefsPass.note(p.run())); assertEquals(0, c.up + c.down + p.up + p.down)
        assertNull(File(p.carry, "files").list())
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
