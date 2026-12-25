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

/** eubooks' books between two devices through one remote folder (docs/EUSUITE.md; eu-common CarryLent). */
class BooksPassTest {
    @get:Rule val tmp = TemporaryFolder()
    private val id = "0123456789abcdef0123456789abcdef"
    private val book = ByteArray(1_200_000) { (it % 251).toByte() }

    private inner class Device(name: String, val remote: File) {
        val carry = tmp.newFolder(name); val elsewhere = FileTree(tmp.newFolder("$name-elsewhere")); val state = HashMap<String, FileState>()
        /** Where its books are: eubooks' library, the only place it lends from. */ val library = tmp.newFolder("library-of-$name"); val from = CarryLent.From.Folder(library)
        val tree = CarryFolderTree(carry, from)
        var up = 0; var down = 0
        fun run(budget: Long = 60_000, giveWay: () -> Boolean = { false }, now: () -> Long = System::currentTimeMillis): BooksPass.Outcome {
            val real = FolderEndpoint(remote)
            val counted = object : Endpoint by real {
                override fun download(ref: String) = real.download(ref).also { down += it.size }
                override fun uploadNew(dirRef: String, name: String, bytes: ByteArray) = real.uploadNew(dirRef, name, bytes).also { up += bytes.size }
                override fun uploadUpdate(ref: String, bytes: ByteArray) = real.uploadUpdate(ref, bytes).also { up += bytes.size }
            }
            return BooksPass.run(tree, elsewhere, counted, state, budget, now, giveWay = giveWay).also { o -> o.pass.error?.let { throw it } }
        }
    }

    @Test fun aLentBookArrivesAndIsNotSentTwice() {
        val remote = tmp.newFolder("remote"); val a = Device("a", remote); val b = Device("b", remote)
        val file = File(a.library, "x.pdf").apply { writeBytes(book) }
        CarryLent.write(a.carry, listOf(CarryLent.Lent("files/$id", file.length(), file)), a.from)
        File(a.carry, "books").mkdirs(); File(a.carry, "books/a.jsonl").writeText("{\"id\":\"$id\"}\n")
        assertTrue(BooksPass.waiting(a.tree, a.state))
        assertTrue(a.run().moved); assertFalse(BooksPass.waiting(a.tree, a.state))
        assertNull("nothing new: nothing said", BooksPass.note(a.run()))
        b.run()
        val parts = (0 until 3).map { File(b.carry, CarryLent.name("files/$id", it)).readBytes() }
        assertArrayEquals(book, parts.reduce { x, y -> x + y })
        // eubooks puts it together, lends it and lets the pieces go: the same standing, nothing travels
        val mine = File(b.library, "x.pdf").apply { writeBytes(book) }
        CarryLent.write(b.carry, listOf(CarryLent.Lent("files/$id", mine.length(), mine)), b.from)
        File(b.carry, "files").listFiles()!!.forEach { it.delete() }
        b.up = 0; b.down = 0; assertFalse(BooksPass.waiting(b.tree, b.state)); b.run(); a.run()
        assertEquals(0, b.up); assertEquals(0, b.down)
        assertTrue("the remote copy stands", File(remote, "eusuite/eubooks/files").list()!!.size == 3)
        // a file lost from the library is no removal
        mine.delete(); b.run(); assertEquals(3, File(b.carry, "files").list()!!.size); a.run(); assertEquals(3, CarryLent.list(a.carry, a.from).size)
        // taken away everywhere: the pieces are empty on every side
        CarryLent.write(a.carry, listOf(CarryLent.Lent("files/$id", book.size.toLong(), File(""), hollow = true)), a.from)
        a.run(); b.run()
        assertTrue(File(remote, "eusuite/eubooks/files").listFiles()!!.all { it.length() == 0L }); assertTrue(File(b.carry, "files").listFiles()!!.all { it.length() == 0L })
    }

    @Test fun aLongLibraryGoesOnWhereItStopped() {
        val remote = tmp.newFolder("remote"); val a = Device("a", remote)
        val file = File(a.library, "x.pdf").apply { writeBytes(book) }
        CarryLent.write(a.carry, listOf(CarryLent.Lent("files/$id", file.length(), file)), a.from)
        File(a.carry, "notes").mkdirs(); File(a.carry, "notes/a.000.jsonl").writeText("{}\n")
        var t = 0L
        val first = a.run(25) { t += 10; t }
        assertTrue(first.more); assertFalse(first.failed); assertTrue("the lines before the books", File(remote, "eusuite/eubooks/notes/a.000.jsonl").isFile)
        assertTrue(BooksPass.note(first)!!.contains("part of your books"))
        assertTrue(BooksPass.waiting(a.tree, a.state)); val sent = a.up
        a.run(); assertFalse(BooksPass.waiting(a.tree, a.state)); assertTrue("what went is not sent again", a.up - sent < book.size + 10 && a.up <= book.size + 10)
    }

    /** The record never waits for a library (2026-12-21): asked before every piece, it stops where it is. */
    @Test fun aLibraryGivesWayToTheRecordAndGoesOnLater() {
        val remote = tmp.newFolder("remote"); val a = Device("a", remote)
        val file = File(a.library, "x.pdf").apply { writeBytes(book) }
        CarryLent.write(a.carry, listOf(CarryLent.Lent("files/$id", file.length(), file)), a.from)
        var asked = 0
        // someone asks for the record after the first piece has gone
        val first = a.run(giveWay = { ++asked > 1 })
        assertTrue(first.more); assertFalse(first.failed)
        assertTrue(BooksPass.waiting(a.tree, a.state))
        val sent = a.up
        assertTrue("something went, not all of it", sent in 1 until book.size)
        a.run(); assertFalse(BooksPass.waiting(a.tree, a.state))
        assertEquals(3, File(remote, "eusuite/eubooks/files").list()!!.size)
        assertTrue("what went is not sent again", a.up <= book.size + 4096)
        assertTrue(BooksPass.BUDGET_ALONGSIDE_MS < BooksPass.BUDGET_MS)
    }

    @Test fun aDeviceWithoutEubooksKeepsNone() {
        val remote = tmp.newFolder("remote"); File(remote, "eusuite/eubooks/files").mkdirs(); File(remote, "eusuite/eubooks/files/$id.00000").writeBytes(book)
        val o = BooksPass.run(null, FileTree(tmp.newFolder("else")), FolderEndpoint(remote), HashMap())
        assertFalse(o.moved); assertFalse(o.failed)
        assertTrue(BooksPass.leftOutOfSuite("eusuite/eubooks/files/x")); assertFalse(BooksPass.leftOutOfSuite("eusuite/eubooksx/y"))
    }

    /** A folder as the remote side. */
    private class FolderEndpoint(private val root: File) : Endpoint {
        override val rootRef = ""
        private fun f(ref: String) = if (ref.isEmpty()) root else File(root, ref)
        private fun ref(d: String, n: String) = if (d.isEmpty()) n else "$d/$n"
        override fun list(dirRef: String) = f(dirRef).listFiles().orEmpty().map { Endpoint.Entry(ref(dirRef, it.name), it.name, it.isDirectory, if (it.isDirectory) null else Digest.md5(it.readBytes())) }
        override fun download(ref: String) = f(ref).readBytes()
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> { f(ref(dirRef, name)).writeBytes(bytes); return ref(dirRef, name) to Digest.md5(bytes) }
        override fun uploadUpdate(ref: String, bytes: ByteArray): String? { f(ref).writeBytes(bytes); return Digest.md5(bytes) }
        override fun createDir(parentRef: String, name: String) = ref(parentRef, name).also { f(it).mkdirs() }
        override fun delete(ref: String) { f(ref).delete() }
    }
}
