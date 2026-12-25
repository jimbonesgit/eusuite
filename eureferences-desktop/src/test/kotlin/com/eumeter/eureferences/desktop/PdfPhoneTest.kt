package com.eumeter.eureferences.desktop

import androidx.compose.ui.graphics.toComposeImageBitmap
import com.eumeter.common.CarryLent
import com.eumeter.eureferences.Mark
import com.eumeter.eureferences.Out
import com.eumeter.eureferences.PdfCarry
import com.eumeter.eureferences.PdfKeep
import com.eumeter.eureferences.ZoteroFetch
import com.eumeter.eureferences.shared.PdfAt
import com.eumeter.eureferences.shared.PdfDoor
import com.eumeter.eureferences.shared.Side
import com.eumeter.eureferences.shared.Store
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executor

/**
 * ONE PDF TO THE PHONE, WHEN ASKED FOR (docs/EUREFERENCES.md "A PDF on the phone, when asked for"). A computer's library
 * and a phone's, each in a folder of its own here, and between them a STAND-IN FOR EUSYNC of a few lines ([Carrier]): it
 * does what the brief in the doc asks of eusync, and reads the computer's list with eu-common's own `CarryLent`, so the two
 * are held to one form. No eusync, no network, no phone: made-up files in a temp folder.
 */
class PdfPhoneTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Executor { it.run() }
    private val never = ZoteroFetch { throw AssertionError("asked $it") }
    private val bib = """
        @article{okafor2019, author = {Okafor, Jane A. and Lindqvist, Bo}, title = {Tidal memory in estuarine sediments}, journal = {Journal of Coastal Studies}, year = {2019}, volume = {12}, pages = {45--47}}
        @book{dubois2018, author = {Dubois, Mireille}, title = {Archives of salt}, year = {2018}, publisher = {Harbour Lane Press}}
    """.trimIndent()

    private var saveTo: File? = null
    private open inner class Desk : Side {
        override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(emptyList())
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(saveTo)
        override fun copy(plain: String, html: String?) {}
        override fun open(address: String) {}
        override val pdf get() = com.eumeter.eubooks.desktop.DeskPdf
        override fun picture(bytes: ByteArray) = org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
        override fun worker(name: String) = now
    }
    /** The phone's side: no file of the computer's is there ([fileOf] finds none), and eusync is behind [door]. */
    private inner class Phone(val dir: File) : Desk() {
        var ready: String? = null; var poked = 0
        val door = object : PdfDoor {
            override val carry = File(dir, "carry"); override val keep = File(dir, "pdf")
            override fun ready() = ready
            override var allowed = false
            override fun poke() { poked++ }
        }
        override val phone = true
        override val pdfs = door
        override fun fileOf(path: String): File? = null
    }

    /**
     * What eusync is asked to do, in little: the pieces the computer lends go to the place it carries to; a phone gets the
     * pieces of what it wants, and of nothing else.
     */
    private inner class Carrier(val computer: File, val phone: Phone) {
        val cloud = File(tmp.root, "cloud/eusuite/eureferences").apply { mkdirs() }
        val brought = ArrayList<String>()
        fun pass() {
            // the computer's half: every lent piece, read out of the PDF itself (eu-common's own reading of `.lent`)
            for ((rel, stat) in CarryLent.list(computer, CarryLent.From.Pdfs)) { val f = File(cloud, rel); val bytes = CarryLent.bytes(computer, rel, CarryLent.From.Pdfs)!!; assertEquals(stat, "${bytes.size}:0"); f.parentFile.mkdirs(); f.writeBytes(bytes) }
            // the phone's half: only when its door is open, and only what its list of wants names
            if (!phone.door.allowed) return
            val want = PdfKeep(phone.door.carry, phone.door.keep) { f, t -> f.writeText(t) }.wantText().lines().filter { it.isNotEmpty() }.map { it.substringBefore('\t') }
            for (f in File(cloud, "files").listFiles().orEmpty().sortedBy { it.name }) {
                val (path, _) = CarryLent.piece("files/${f.name}")!!
                if (path !in want) continue
                val to = File(phone.door.carry, "files/${f.name}"); if (to.isFile && to.length() == f.length()) continue
                to.parentFile.mkdirs(); f.copyTo(to, overwrite = true); brought += f.name
            }
        }
    }

    private fun paper(f: File): File {
        PDDocument().use { d ->
            val font = PDType1Font(Standard14Fonts.FontName.HELVETICA)
            val p = PDPage(PDRectangle.A4); d.addPage(p)
            PDPageContentStream(d, p).use { c -> c.beginText(); c.setFont(font, 14f); c.newLineAtOffset(72f, 760f); c.showText("Tidal memory in estuarine sediments"); c.endText() }
            d.save(f)
        }
        return f
    }
    /** Not a PDF anyone opens: 1.2 MB of made-up bytes under a PDF's name, so it is more than two pieces. */
    private fun big(f: File): File { val r = java.util.Random(7); f.outputStream().use { o -> repeat(12) { n -> o.write(ByteArray(100_000).also(r::nextBytes).also { b -> if (n == 0) "%PDF-1.4\n".toByteArray().copyInto(b) }) } }; return f }

    private class Both(val computer: Store, val phone: Store, val side: PdfPhoneTest.Phone, val carrier: PdfPhoneTest.Carrier, val small: File, val large: File)

    /** A computer with two works, a PDF linked to each, that lends them; and a phone that took the computer's library file. */
    private fun both(): Both {
        val cdir = File(tmp.root, "computer"); val pdir = File(tmp.root, "phone")
        val small = paper(File(tmp.root, "papers/okafor-2019.pdf").apply { parentFile.mkdirs() }); val large = big(File(tmp.root, "papers/dubois-2018.pdf"))
        val c = Store(cdir, Desk(), now, now, never); c.fromText(bib); c.brought = null
        val okafor = c.rows.first { it.work.title.startsWith("Tidal") }; val dubois = c.rows.first { it.work.title.startsWith("Archives") }
        c.link(okafor.id, small.path, small.name); c.link(dubois.id, large.path, large.name)
        // marked on the computer before its content was ever read: the mark stands under the path
        c.keepMark(okafor.id, small.path, Mark("m-early", "highlight", 0, listOf(listOf(72f, 70f, 60f, 14f)), "Tidal memory", made = "2026-12-21T10:00:00Z"))
        c.lend(true)
        saveTo = File(tmp.root, "library.json"); c.export(null, Out.EVERYTHING)
        val side = Phone(pdir); val p = Store(pdir, side, now, now, never); p.fromFiles(listOf(saveTo!!)); p.brought = null
        return Both(c, p, side, Carrier(File(cdir, "carry"), side), small, large)
    }
    private fun Store.file(title: String) = rows.first { it.work.title.startsWith(title) }.about.files.single()
    private fun Store.id(title: String) = rows.first { it.work.title.startsWith(title) }.id

    @Test fun `the computer lends its PDFs in the family's own form, and names each by what is in it`() {
        val b = both(); val c = b.computer
        assertEquals("the same sizes and names as eu-common's", CarryLent.PIECE, PdfCarry.PIECE); assertEquals(CarryLent.FILE, PdfCarry.LENT)
        val f = c.file("Tidal"); assertEquals(PdfCarry.hash(b.small), f.hash); assertEquals(b.small.length(), f.size); assertTrue(PdfCarry.isHash(f.hash))
        assertEquals(CarryLent.name("files/${f.hash}", 3), PdfCarry.piece(f.hash, 3)); assertEquals(CarryLent.pieces(1_200_000), PdfCarry.pieces(1_200_000))
        val lent = CarryLent.read(File(tmp.root, "computer/carry")); assertEquals(setOf("files/${f.hash}", "files/${c.file("Archives").hash}"), lent.map { it.path }.toSet())
        assertEquals("nothing is copied: the piece is read out of the PDF where it is", b.small.readBytes().toList(), CarryLent.bytes(File(tmp.root, "computer/carry"), PdfCarry.piece(f.hash, 0), CarryLent.From.Pdfs)!!.toList())
        assertEquals(3, lent.first { it.size == 1_200_000L }.pieces); assertTrue(c.lendSaid, c.lendSaid.startsWith("2 PDFs, 1.1 MB"))
        // the mark made before the file was read follows its content now
        assertTrue(File(tmp.root, "computer/annotations.json").readText().contains("\"${f.hash}\"")); assertEquals(listOf("m-early"), c.marksNow(c.id("Tidal"), f.hash).map { it.id })
        // switched off: what was lent goes on as empty pieces, so its room is given back; and on again it is whole again
        c.lend(false); assertTrue(CarryLent.read(File(tmp.root, "computer/carry")).all { it.hollow }); assertEquals("0:0", CarryLent.list(File(tmp.root, "computer/carry"), CarryLent.From.Pdfs).values.first())
        c.lend(true); assertTrue(CarryLent.read(File(tmp.root, "computer/carry")).none { it.hollow })
        // a PDF that is no longer linked is no longer lent
        c.unlink(c.id("Archives"), b.large.path); c.lendNow(); assertEquals(listOf(true), CarryLent.read(File(tmp.root, "computer/carry")).filter { it.size == 1_200_000L }.map { it.hollow })
    }

    @Test fun `the phone has the whole library and no PDF, gets the one it asks for, and lets it go again`() {
        val b = both(); val p = b.phone; val f = p.file("Tidal"); val g = p.file("Archives")
        // the library came whole: both works, what names each file, the mark; and not one byte of a PDF
        assertEquals(2, p.rows.size); assertEquals(PdfCarry.hash(b.small), f.hash); assertEquals(1_200_000L, g.size)
        assertEquals(PdfAt.Away(b.small.length()), p.pdfAt(f)); assertEquals(listOf("m-early"), p.marksNow(p.id("Tidal"), f.hash).map { it.id })
        b.carrier.pass(); p.lookPdfs(); assertFalse("nothing comes by itself", File(tmp.root, "phone/carry").exists()); assertEquals(emptyMap<String, PdfAt>(), p.pdfs)
        // eusync is not there, or too old to bring one file: said, and its door stays shut
        b.side.ready = "eusync is not on this phone."; p.getPdf(f); assertNull(p.pdfAsk); assertFalse(b.side.door.allowed); assertEquals(PdfAt.Away(f.size), p.pdfAt(f))
        // the first time the person is asked; "no" leaves everything as it was
        b.side.ready = null; p.getPdf(f); assertEquals(f, p.pdfAsk); assertFalse(b.side.door.allowed); p.pdfAsk = null; b.carrier.pass(); assertFalse(File(tmp.root, "phone/carry").exists())
        // the big one, said yes to: asked for, eusync told, and its three pieces come, and only its
        p.getPdf(g, agreed = true); assertTrue(b.side.door.allowed); assertEquals(1, b.side.poked); assertEquals(PdfAt.Coming(0, 3, 1_200_000), p.pdfAt(g)); assertTrue(p.pdfWaiting)
        b.carrier.pass(); assertEquals(3, b.carrier.brought.size); assertTrue(b.carrier.brought.all { it.startsWith(g.hash) })
        File(tmp.root, "phone/carry/files/${g.hash}.00002").delete(); p.lookPdfs(); assertEquals("two of three so far", PdfAt.Coming(2, 3, 1_200_000), p.pdfAt(g))
        b.carrier.pass(); p.lookPdfs(); assertEquals(PdfAt.Here(1_200_000), p.pdfAt(g)); assertFalse(p.pdfWaiting)
        assertEquals("what came is what the computer has", b.large.readBytes().toList(), File(tmp.root, "phone/pdf/${g.hash}.pdf").readBytes().toList())
        assertEquals("the pieces are gone and it is no longer wanted", emptyList<String>(), File(tmp.root, "phone/carry/files").list().orEmpty().toList()); assertEquals("", PdfKeep(b.side.door.carry, b.side.door.keep) { x, t -> x.writeText(t) }.wantText())
        assertEquals(PdfAt.Away(f.size), p.pdfAt(f))
        // the one that can be read: asked for (no second question), brought, opened here with the mark that came with the library
        b.carrier.brought.clear(); p.getPdf(f); assertNull(p.pdfAsk); b.carrier.pass(); p.lookPdfs(); assertEquals(listOf("${f.hash}.00000"), b.carrier.brought); assertEquals(PdfAt.Here(f.size), p.pdfAt(f))
        p.read(p.id("Tidal"), f); val r = p.reading!!; assertNull(p.problem); assertEquals(1, r.count); assertEquals(listOf("m-early"), r.marks.map { it.id })
        // marked on the phone; the library file taken back to the computer brings the mark to the same PDF there
        p.keepMark(p.id("Tidal"), r.key, Mark("m-phone", "note", 0, listOf(listOf(100f, 200f, 12f, 12f)), comment = "check the cores", made = "2026-12-21T12:00:00Z")); p.closeReading()
        saveTo = File(tmp.root, "back.json"); p.export(null, Out.EVERYTHING); b.computer.fromFiles(listOf(saveTo!!)); b.computer.brought = null
        assertEquals(listOf("m-early", "m-phone"), b.computer.marksNow(b.computer.id("Tidal"), f.hash).map { it.id }.sorted()); assertEquals("the computer's link is its own path still", b.small.path, b.computer.file("Tidal").path)
        // let go: the copy here goes, the marks and the work stay, and it can be asked for again
        p.letGoPdf(listOf(f.hash)); assertEquals(PdfAt.Away(f.size), p.pdfAt(f)); assertFalse(File(tmp.root, "phone/pdf/${f.hash}.pdf").exists()); assertEquals(2, p.marksNow(p.id("Tidal"), f.hash).size)
        assertEquals(setOf(g.hash), p.pdfs.keys)
        // stopped while it comes: no longer wanted, the piece that had come deleted
        p.getPdf(f); b.carrier.pass(); p.stopPdf(f); assertEquals(PdfAt.Away(f.size), p.pdfAt(f)); assertEquals(emptyList<String>(), File(tmp.root, "phone/carry/files").list().orEmpty().toList())
    }

    @Test fun `what arrives broken, or is no longer offered, is said and never kept`() {
        val b = both(); val p = b.phone; val f = p.file("Tidal"); val g = p.file("Archives"); b.side.door.allowed = true
        p.getPdf(g); b.carrier.pass(); File(tmp.root, "phone/carry/files/${g.hash}.00001").let { x -> x.writeBytes(ByteArray(x.length().toInt())) }
        p.lookPdfs(); assertEquals(PdfAt.Away(g.size), p.pdfAt(g)); assertFalse(File(tmp.root, "phone/pdf/${g.hash}.pdf").exists()); assertFalse(File(tmp.root, "phone/pdf/${g.hash}.pdf.part").exists())
        assertEquals("not fetched in a circle", "", PdfKeep(b.side.door.carry, b.side.door.keep) { x, t -> x.writeText(t) }.wantText())
        // the computer stopped lending: the pieces come empty, and that is said
        b.computer.lend(false); p.getPdf(f); b.carrier.pass(); p.lookPdfs(); assertEquals(PdfAt.Away(f.size), p.pdfAt(f)); assertFalse(File(tmp.root, "phone/pdf/${f.hash}.pdf").exists())
        // a library file from a computer that never read its PDFs: nothing to ask by, and the row says so
        val bare = Store(File(tmp.root, "phone2"), Phone(File(tmp.root, "phone2")), now, now, never); bare.fromText(bib); bare.brought = null
        bare.link(bare.id("Tidal"), "/home/someone/papers/okafor-2019.pdf", "okafor-2019.pdf"); assertEquals(PdfAt.Unknown, bare.pdfAt(bare.file("Tidal"))); bare.getPdf(bare.file("Tidal")); assertNull(bare.pdfAsk)
    }

    @Test fun `on the phone's screen the row says where the PDF is, asks once, shows it coming, and removes it`() {
        val b = both(); val p = b.phone; val g = p.file("Archives")
        Screen(p, 400, 800).use {
            pump(); press("All works"); press("Archives of salt"); pump()
            assertTrue(has("On your computer, 1.1 MB. Not on this phone.")); assertFalse(has("Open with my default program")); shot("70-phone-pdf-away")
            assertEquals("the button is there once, at the top", 1, words().count { it.first.startsWith("Get the PDF") }); press("Get the PDF (1.1 MB)"); pump(); assertTrue(has("Let eusync bring it?")); shot("71-phone-pdf-ask")
            press("Let eusync bring it"); pump(); assertTrue(has("Asked for. eusync brings it: 0 of 3 parts so far.")); assertTrue(has("Stop"))
            b.carrier.pass(); File(tmp.root, "phone/carry/files/${g.hash}.00002").delete(); p.lookPdfs(); pump(); assertTrue(has("Coming: 2 of 3 parts, 1.1 MB.")); shot("72-phone-pdf-coming")
            b.carrier.pass(); p.lookPdfs(); pump(); assertTrue(has("On this phone, 1.1 MB.")); assertTrue(has("Remove from this phone")); shot("73-phone-pdf-here")
            press("Remove from this phone"); pump(); assertTrue(has("Get the PDF (1.1 MB)")); assertNotNull(p.pdfAt(g) as? PdfAt.Away)
        }
    }

    @Test fun `bring my PDFs over says what it takes first, copies a file at a time, goes on after a stop, and changes nothing where they stood`() {
        val cdir = File(tmp.root, "c2"); val zotero = File(tmp.root, "Zotero/storage/ABCD1234").apply { mkdirs() }
        val small = paper(File(zotero, "okafor-2019.pdf")); val large = big(File(tmp.root, "papers2/dubois-2018.pdf").apply { parentFile.mkdirs() })
        val c = Store(cdir, Desk(), now, now, never); c.fromText(bib); c.brought = null
        c.link(c.id("Tidal"), small.path, "Okafor 2019 - Tidal memory.pdf"); c.link(c.id("Archives"), large.path, large.name); c.link(c.id("Archives"), "/nowhere/gone.pdf", "gone.pdf")
        c.keepMark(c.id("Tidal"), small.path, Mark("m-early", "highlight", 0, listOf(listOf(72f, 70f, 60f, 14f)), "Tidal memory", made = "2026-12-21T10:00:00Z"))
        val before = small.readBytes().toList() to large.readBytes().toList(); val stamp = small.lastModified()
        // counted and weighed, nothing copied
        c.planPdfs(); val p = c.pdfPlan!!; assertEquals(3, p.all); assertEquals(2, p.toBring); assertEquals(small.length() + large.length(), p.bytes); assertEquals(0, p.own); assertEquals(1, p.missing); assertTrue(p.free > 0)
        assertFalse(File(cdir, "pdfs").exists()); assertFalse(c.lending)
        c.bringPdfs(); assertFalse(c.bringing); assertTrue(c.bringSaid, c.bringSaid.startsWith("2 PDFs brought over, 1.1 MB."))
        // each is eureferences' own now, under what names its content, the link points there and keeps its name; the old files are as they were
        val f = c.file("Tidal"); assertEquals(File(cdir, "pdfs/${f.hash}.pdf").path, f.path); assertEquals("Okafor 2019 - Tidal memory.pdf", f.name); assertEquals(before.first, File(f.path).readBytes().toList())
        assertEquals(before, small.readBytes().toList() to large.readBytes().toList()); assertEquals(stamp, small.lastModified())
        assertEquals(listOf("m-early"), c.marksNow(c.id("Tidal"), f.hash).map { it.id })
        // and lent from there, so a phone can get one
        assertTrue(c.lending); assertEquals(setOf(File(cdir, "pdfs/${f.hash}.pdf").path, File(cdir, "pdfs/${PdfCarry.hash(large)}.pdf").path), CarryLent.read(File(cdir, "carry")).map { it.file.path }.toSet())
        c.planPdfs(); assertEquals(2, c.pdfPlan!!.own); assertEquals(0, c.pdfPlan!!.toBring)
        c.bringPdfs(); assertTrue("nothing left: nothing done twice", c.bringSaid.startsWith("0 PDFs brought over"))
        c.read(c.id("Tidal"), c.file("Tidal")); assertNull(c.problem); assertEquals(listOf("m-early"), c.reading!!.marks.map { it.id }); c.closeReading()
        // a copy that was cut short is not taken for the file: it is made again
        val d = Store(File(tmp.root, "c3"), Desk(), now, now, never); d.fromText(bib); d.brought = null; d.link(d.id("Archives"), large.path, large.name)
        File(tmp.root, "c3/pdfs").mkdirs(); File(tmp.root, "c3/pdfs/${PdfCarry.hash(large)}.pdf").writeBytes(ByteArray(10))
        d.bringPdfs(); assertEquals(large.length(), File(d.file("Archives").path).length()); assertEquals(PdfCarry.hash(large), PdfCarry.hash(File(d.file("Archives").path)))
    }
}
