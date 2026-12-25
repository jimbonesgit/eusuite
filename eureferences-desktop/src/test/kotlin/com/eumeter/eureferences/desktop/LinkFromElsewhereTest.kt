package com.eumeter.eureferences.desktop

import androidx.compose.ui.graphics.toComposeImageBitmap
import com.eumeter.common.CarryLent
import com.eumeter.eureferences.PdfCarry
import com.eumeter.eureferences.ZoteroFetch
import com.eumeter.eureferences.shared.Side
import com.eumeter.eureferences.shared.Store
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executor

/**
 * A LINK THAT ANOTHER DEVICE WROTE, OR SOMEONE ELSE PUT INTO THE STORAGE, SENDS NO FILE OF THIS COMPUTER (docs/EUSYNC_SPEC.md
 * §17; eureferences-core LinksFromElsewhere). A linked file is a path and a title: `~/.ssh/id_ed25519` under "paper.pdf"
 * came with the library's lines, was lent as a PDF, and eusync uploaded it. Two libraries, made-up files, no eusync.
 */
class LinkFromElsewhereTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Executor { it.run() }
    private val never = ZoteroFetch { throw AssertionError("asked $it") }
    private val bib = "@book{berg2014, author = {Berg, Ada}, title = {Mud}, year = {2014}}"
    private inner class Desk(override val deviceName: String) : Side {
        override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(emptyList())
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(null)
        override fun copy(plain: String, html: String?) {}
        override fun open(address: String) {}
        override fun picture(bytes: ByteArray) = org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
        override fun worker(name: String) = now
    }
    private val mine by lazy { File(tmp.root, "mine") }; private val other by lazy { File(tmp.root, "other") }
    private fun store(dir: File) = Store(dir, Desk(dir.name), now, now, never)
    private fun carry() { for ((from, to) in listOf(mine to other, other to mine)) File(from, "carry/log").listFiles().orEmpty().forEach { f -> File(to, "carry/log/${f.name}").let { t -> if (!t.exists() || t.length() < f.length()) f.copyTo(t, overwrite = true) } } }
    private fun round(a: Store, b: Store) = repeat(2) { carry(); a.carryLook(); b.carryLook() }
    private fun lent() = CarryLent.read(File(mine, "carry")).filter { !it.hollow }.map { it.file.path }
    private fun pdf(name: String, text: String) = File(tmp.root, name).apply { parentFile.mkdirs(); writeText("%PDF-1.4\n$text") }

    @Test fun `a path another device wrote is not read, named or lent, and what the person linked here is`() {
        val key = File(tmp.root, "ssh/id_ed25519").apply { parentFile.mkdirs(); writeText("made-up private key") }; val statement = pdf("Downloads/statement.pdf", "made-up money"); val paper = pdf("papers/mud.pdf", "mud")
        val a = store(mine); val b = store(other); a.fromText(bib); a.brought = null; a.carry(true); b.carry(true); round(a, b); val id = a.rows.single().id
        a.link(id, paper.path, "mud.pdf"); a.lend(true)
        b.link(id, key.path, "paper.pdf"); b.link(id, statement.path, "statement.pdf"); round(a, b)
        assertEquals("the links are on the work here", 3, a.row(id)!!.about.files.size)
        a.lendNow(); a.bringPdfs(); a.lendNow()
        assertTrue("${lent()}", lent().all { it.startsWith(File(mine, "pdfs").path) }); assertEquals(1, lent().size); assertEquals("mud", File(lent().single()).readText().substringAfter('\n'))
        val said = File(mine, "carry").walkTopDown().filter { it.isFile }.joinToString("") { it.readText() }
        assertFalse("not even what names their content is said", PdfCarry.hash(key) in said || PdfCarry.hash(statement) in said)
        assertTrue(a.lendSaid, "1 is called a PDF and is none" in a.lendSaid); assertEquals("and the one that is, is asked about", listOf(statement.path), a.lendAsk.map { it.second.path })
        // opened again: still not
        val again = store(mine); again.lendNow(); assertEquals(1, lent().size)
        // the person links the same file here themselves: their own word
        again.link(id, statement.path, "statement.pdf"); again.lendNow(); assertTrue("${lent()}", statement.path in lent()); assertFalse(key.path in lent())
    }

    @Test fun `two computers with the same file at the same place both lend it, once one has said what is in it`() {
        val paper = pdf("papers/mud.pdf", "mud"); val a = store(mine); val b = store(other); a.fromText(bib); a.brought = null; a.carry(true); b.carry(true); round(a, b); val id = a.rows.single().id
        b.link(id, paper.path, "mud.pdf"); b.lend(true); round(a, b)
        a.lend(true); assertEquals(listOf(paper.path), lent())
        // another file of the same length stands there now: not what the line says
        paper.writeText("%PDF-1.4\nMUD"); a.lendNow(); assertEquals(emptyList<String>(), lent())
    }

    @Test fun `a library carried before the list was kept, its own links stay its own`() {
        val paper = pdf("papers/mud.pdf", "mud"); val statement = pdf("Downloads/statement.pdf", "made-up money")
        val a = store(mine); val b = store(other); a.fromText(bib); a.brought = null; a.carry(true); b.carry(true); round(a, b); val id = a.rows.single().id
        a.link(id, paper.path, "mud.pdf"); b.link(id, statement.path, "statement.pdf"); round(a, b)
        assertTrue(File(mine, "links-elsewhere.txt").delete())
        store(mine).lend(true); assertEquals(listOf(paper.path), lent())
    }

    @Test fun `a file that came from another device is read once, and changed here it is shared again on one press`() {
        val papers = (1..5).map { pdf("papers/mud$it.pdf", "mud number $it") }; val a = store(mine); val b = store(other); a.fromText(bib); a.brought = null; a.carry(true); b.carry(true); round(a, b); val id = a.rows.single().id
        for (p in papers) b.link(id, p.path, p.name); b.lend(true); round(a, b); a.lend(true); assertEquals(5, lent().size)
        // remembered by size and time: with the same size and time another content is not even opened (so a start costs nothing), and a new time is read again
        val known = File(mine, "file-hashes.txt").readText(); assertEquals(5, known.lines().count { it.isNotEmpty() })
        val t = papers[0].lastModified(); papers[0].writeText("%PDF-1.4\nMUD number 1"); papers[0].setLastModified(t); store(mine).lendNow(); assertEquals("it was not read", known, File(mine, "file-hashes.txt").readText())
        // marked up here in another program: no longer what the other device knew. It is named, asked about once, and shared again
        papers[1].writeText("%PDF-1.4\nmud number 2, with a mark"); papers[1].setLastModified(t + 5000); a.lendNow()
        assertEquals(listOf(papers[1].path), a.lendAsk.map { it.second.path }); assertFalse(papers[1].path in lent())
        a.lendMine(); assertTrue(a.lendAsk.isEmpty()); assertTrue(papers[1].path in lent()); assertEquals(5, lent().size)
    }

    @Test fun `what this computer's own Zotero names is this computer's own`() {
        val home = File(tmp.root, "home"); com.eumeter.eureferences.MadeUpZotero(home).build()
        fun with(dir: File) = Store(dir, object : Side by Desk(dir.name) { override val zoteroHome = home; override fun worker(name: String) = now }, now, now, never)
        val a = with(mine); val b = with(other); b.readZotero(); b.brought = null; b.carry(true); a.carry(true); round(a, b)
        a.lend(true); assertTrue("the other has not said what is in them", lent().isEmpty() && a.lendAsk.isNotEmpty())
        a.readZotero(); a.lendNow(); assertTrue("${a.lendSaid} ${a.lendAsk.map { it.second.path }}", lent().isNotEmpty() && a.lendAsk.isEmpty())
    }

    @Test fun `what is called a PDF and is none is not lent`() {
        val page = File(tmp.root, "papers/page.pdf").apply { parentFile.mkdirs(); writeText("<html>made up</html>") }; val a = store(mine); a.fromText(bib); a.brought = null; val id = a.rows.single().id
        a.link(id, page.path, "page.pdf"); a.lend(true); assertEquals(emptyList<String>(), lent())
    }
}
