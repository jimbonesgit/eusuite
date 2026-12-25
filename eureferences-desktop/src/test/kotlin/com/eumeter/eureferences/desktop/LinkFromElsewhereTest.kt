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
        assertTrue(a.lendSaid, "2 are not lent" in a.lendSaid)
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

    @Test fun `what is called a PDF and is none is not lent`() {
        val page = File(tmp.root, "papers/page.pdf").apply { parentFile.mkdirs(); writeText("<html>made up</html>") }; val a = store(mine); a.fromText(bib); a.brought = null; val id = a.rows.single().id
        a.link(id, page.path, "page.pdf"); a.lend(true); assertEquals(emptyList<String>(), lent())
    }
}
