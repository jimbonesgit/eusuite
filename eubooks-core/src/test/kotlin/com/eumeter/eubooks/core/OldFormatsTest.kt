package com.eumeter.eubooks.core

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/** An old Word file and the comics packed otherwise than as a zip, made up here (the .doc written by hand from [MS-CFB] and [MS-DOC]). */
class OldFormatsTest {
    private fun <T> read(name: String, b: ByteArray, use: (Epub) -> T): T {
        val f = KindleFiles.file(name, b); val out = File(f.path + ".epub").apply { deleteOnExit() }
        BookFiles.convert(f, name, out, null)
        return Epub.open(out).use(use)
    }
    private fun fails(name: String, b: ByteArray): String = try { BookFiles.convert(KindleFiles.file(name, b), name, File.createTempFile("eubooks", "out").apply { deleteOnExit() }, null); fail("opened"); "" } catch (e: BookException) { e.message!! }

    private fun le(v: Long, n: Int) = ByteArray(n) { (v shr (8 * it)).toByte() }
    private fun put(b: ByteArray, at: Int, v: Long, n: Int) { for (i in 0 until n) b[at + i] = (v shr (8 * i)).toByte() }

    /** A Word 97 file: a file of files (512-byte sectors), the document in its large part, its table in the small one. */
    private fun doc(flags: Int = 0x0200): ByteArray {
        val one = "One\rLe caf\u00e9 was closed.\r".toByteArray(charset("windows-1252"))
        val twoText = "CHAPTER II\r\u65e5\u672c\u8a9e here \u0013 HYPERLINK \"x\" \u0014shown\u0015 end.\u001f\r"
        val two = twoText.toByteArray(Charsets.UTF_16LE)
        val notes = "FOOTNOTE TEXT\r".toByteArray(charset("windows-1252"))
        val wd = ByteArray(8192)
        put(wd, 0, 0xA5EC, 2); put(wd, 2, 0x00C1, 2); put(wd, 0x0A, flags.toLong(), 2)
        put(wd, 0x4C, (one.size + twoText.length).toLong(), 4); put(wd, 0x50, notes.size.toLong(), 4)
        val at1 = 0x800; val at2 = at1 + one.size + 1; val at3 = at2 + two.size
        one.copyInto(wd, at1); two.copyInto(wd, at2); notes.copyInto(wd, at3)
        val cps = listOf(0, one.size, one.size + twoText.length, one.size + twoText.length + notes.size)
        val plc = cps.fold(ByteArray(0)) { a, c -> a + le(c.toLong(), 4) } +
            listOf(at1 * 2L or 0x40000000L, at2.toLong(), at3 * 2L or 0x40000000L).fold(ByteArray(0)) { a, fc -> a + le(0, 2) + le(fc, 4) + le(0, 2) }
        val table = byteArrayOf(1) + le(2, 2) + byteArrayOf(9, 9) + byteArrayOf(2) + le(plc.size.toLong(), 4) + plc
        put(wd, 0x01A2, 0, 4); put(wd, 0x01A6, table.size.toLong(), 4)

        val sec = 512; val wdSecs = wd.size / sec
        val out = ByteArray(sec * (5 + wdSecs)) { 0 }
        byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()).copyInto(out, 0)
        put(out, 0x18, 0x3E, 2); put(out, 0x1A, 3, 2); put(out, 0x1C, 0xFFFE, 2); put(out, 0x1E, 9, 2); put(out, 0x20, 6, 2)
        put(out, 0x2C, 1, 4); put(out, 0x30, 1, 4); put(out, 0x38, 4096, 4); put(out, 0x3C, 2, 4); put(out, 0x40, 1, 4); put(out, 0x44, 0xFFFFFFFEL, 4)
        for (i in 0 until 109) put(out, 0x4C + 4 * i, if (i == 0) 0 else 0xFFFFFFFFL, 4)
        fun s(n: Int) = (n + 1) * sec
        // sector 0: the chains
        for (i in 0 until 128) put(out, s(0) + 4 * i, when { i == 0 -> 0xFFFFFFFDL; i in 1..3 -> 0xFFFFFFFEL; i in 4 until 4 + wdSecs -> if (i == 3 + wdSecs) 0xFFFFFFFEL else i + 1L; else -> 0xFFFFFFFFL }, 4)
        // sector 1: the names
        fun entry(i: Int, name: String, type: Int, start: Long, size: Long) {
            val o = s(1) + 128 * i
            name.toByteArray(Charsets.UTF_16LE).copyInto(out, o); put(out, o + 0x40, name.length * 2L + 2, 2); out[o + 0x42] = type.toByte()
            for (p in listOf(0x44, 0x48, 0x4C)) put(out, o + p, 0xFFFFFFFFL, 4)
            put(out, o + 0x74, start, 4); put(out, o + 0x78, size, 4)
        }
        val minis = (table.size + 63) / 64
        entry(0, "Root Entry", 5, 3, minis * 64L); entry(1, "WordDocument", 2, 4, wd.size.toLong()); entry(2, "1Table", 2, 0, table.size.toLong())
        // sector 2: the small part's chains; sector 3: the small part
        for (i in 0 until 128) put(out, s(2) + 4 * i, when { i < minis - 1 -> i + 1L; i == minis - 1 -> 0xFFFFFFFEL; else -> 0xFFFFFFFFL }, 4)
        table.copyInto(out, s(3))
        wd.copyInto(out, s(4))
        return out
    }

    @Test fun `an old Word file, its words`() = read("Lamps.doc", doc()) { b ->
        assertEquals("Lamps", b.title)
        val t = b.chapters.joinToString("\n") { it.text }
        assertEquals("One\nLe caf\u00e9 was closed.\nCHAPTER II\n\u65e5\u672c\u8a9e here shown end.", t)
        assertEquals(listOf("CHAPTER II"), b.toc.map { it.title })
    }
    @Test fun `an old Word file with a password, or not a document, says so`() {
        assertTrue(fails("a.doc", doc(0x0300)).contains("password"))
        assertTrue(fails("a.doc", doc().also { x -> "Workbook\u0000\u0000\u0000\u0000".toByteArray(Charsets.UTF_16LE).copyInto(x, 2 * 512 + 128) }).contains("no Word document"))
    }
    @Test(timeout = 120_000) fun `a cut-off or scrambled Word file never crashes`() {
        val good = doc(); val r = java.util.Random(5)
        repeat(1500) { i ->
            val b = if (i % 4 == 0) good.copyOf(1 + r.nextInt(good.size - 1)) else good.copyOf().also { x -> repeat(1 + r.nextInt(8)) { x[8 + r.nextInt(if (i % 2 == 0) 2560 else x.size - 8)] = r.nextInt(256).toByte() } }
            try { read("a.doc", b) { e -> e.chapters.map { it.text } } } catch (e: BookException) { assertTrue(e.message!!.isNotBlank()) }
        }
    }

    private fun sevenZ(vararg f: Pair<String, ByteArray>): ByteArray {
        val file = File.createTempFile("eubooks", ".7z").apply { deleteOnExit() }
        org.apache.commons.compress.archivers.sevenz.SevenZOutputFile(file).use { z -> for ((n, b) in f) { val e = z.createArchiveEntry(File(n), n); z.putArchiveEntry(e); z.write(b); z.closeArchiveEntry() } }
        return file.readBytes()
    }
    private fun tar(vararg f: Pair<String, ByteArray>) = ByteArrayOutputStream().also { o -> org.apache.commons.compress.archivers.tar.TarArchiveOutputStream(o).use { t -> for ((n, b) in f) { val e = org.apache.commons.compress.archivers.tar.TarArchiveEntry(n); e.size = b.size.toLong(); t.putArchiveEntry(e); t.write(b); t.closeArchiveEntry() } } }.toByteArray()
    private val info = "<ComicInfo><Series>Lamps</Series><Number>2</Number><Writer>Ada Example</Writer></ComicInfo>".toByteArray()
    private fun pages(b: Epub) {
        assertEquals("Lamps #2", b.title); assertEquals(listOf("Ada Example"), b.authors)
        assertTrue(b.fixed); assertEquals(3, b.chapters.size); assertTrue(b.chapters.all { c -> (c.blocks.singleOrNull() as? Picture)?.let { b.resource(it.src) != null } == true }); assertNotNull(b.cover)
        assertEquals(listOf("1", "2", "3"), b.pages.map { it.label })
        // page 2 before page 10: the second chapter is the one that was packed last
        assertEquals("img/p2.gif", (b.chapters[1].blocks.single() as Picture).src)
    }
    private val gif = "GIF89a".toByteArray() + ByteArray(20)
    private val files = arrayOf("ch1/p10.png" to KindleFiles.png, "ch1/p1.png" to KindleFiles.png, "ComicInfo.xml" to info, "notes.txt" to "x".toByteArray(), "ch1/p2.gif" to gif)

    @Test fun `a comic packed as 7z`() = read("a.cb7", sevenZ(*files)) { pages(it) }
    @Test fun `a comic packed as tar`() = read("a.cbt", tar(*files)) { pages(it) }
    @Test fun `a comic packed as a zip still reads the same`() = read("a.cbz", ByteArrayOutputStream().also { o -> java.util.zip.ZipOutputStream(o).use { z -> for ((n, b) in files) { z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(b); z.closeEntry() } } }.toByteArray()) { pages(it) }
    @Test fun `a 7z with no pictures, a cut-off one, and RAR say why`() {
        assertTrue(fails("a.7z.cb7", sevenZ("book.txt" to "words".toByteArray())).contains("holds no pictures"))
        val good = sevenZ(*files)
        assertTrue(fails("a.cb7", good.copyOf(good.size - 20)).contains("7z"))
        assertTrue(fails("a.cbr", "Rar!\u001a\u0007\u0000xxxx".toByteArray(Charsets.ISO_8859_1)).contains("RAR"))
        val r = java.util.Random(3)
        repeat(300) { try { read("a.cb7", good.copyOf().also { x -> repeat(1 + r.nextInt(4)) { x[6 + r.nextInt(x.size - 6)] = r.nextInt(256).toByte() } }) { e -> e.chapters.size } } catch (e: BookException) { assertTrue(e.message!!.isNotBlank()) } }
    }
}
