package com.eumeter.eubooks.core

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Kindle's KFX, on the made-up book of [KfxFiles] (no real KFX file is at hand: docs/EUBOOKS.md §6 says what that means). */
class KfxTest {
    private fun <T> read(name: String, b: ByteArray, use: (Epub) -> T): T {
        val f = KindleFiles.file(name, b); val out = File(f.path + ".epub").apply { deleteOnExit() }
        val before = f.readBytes()
        BookFiles.convert(f, name, out, null)
        assertArrayEquals("the person's file is never changed", before, f.readBytes())
        assertEquals("nothing left beside the book", emptyList<String>(), out.parentFile.list()!!.filter { it.startsWith(".${out.name}") })
        return Epub.open(out).use(use)
    }
    private fun fails(name: String, b: ByteArray): BookException = try { BookFiles.convert(KindleFiles.file(name, b), name, File.createTempFile("eubooks", "out").apply { deleteOnExit() }, null); throw AssertionError("opened") } catch (e: BookException) { e }
    private fun zip(vararg f: Pair<String, ByteArray>) = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> for ((n, b) in f) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } } }.toByteArray()

    private fun whole(b: Epub, pictures: Boolean = true, names: Boolean = true) {
        if (names) { assertEquals("The Keeper's Book", b.title); assertEquals(listOf("Ada Example"), b.authors); assertEquals("en", b.language) }
        assertEquals(2, b.chapters.size)
        assertEquals(listOf("First Light" to 0, "Second Light" to 0, "A note" to 1), b.toc.map { it.title to it.depth })
        for (t in b.toc.take(2)) assertTrue("${t.title} lands on its words", b.chapters[t.chapter].text.startsWith(t.title, t.offset))
        assertTrue(b.chapters[b.toc[2].chapter].text.startsWith("1. The lamp is made up.", b.toc[2].offset))
        val paras = b.chapters.flatMap { it.blocks }.filterIsInstance<Para>()
        assertEquals(listOf("First Light", "Second Light"), paras.filter { it.kind == ParaKind.H1 }.map { it.text })
        for (w in KfxFiles.words) assertTrue(w.take(30), paras.any { it.text == w })
        assertTrue(b.chapters[1].blocks.last() is Rule)
        // slanted words, a link to a note, a link out
        val p = paras.first { it.text.startsWith("The lamp was lit") }
        assertEquals("lamp", p.styles.single { it.italic }.let { p.text.substring(it.start, it.end) })
        val (k, o) = b.locate(p.styles.single { it.href != null && p.text.substring(it.start, it.end) == "note" }.href!!)!!
        assertTrue(b.chapters[k].text.startsWith("1. The lamp is made up.", o))
        assertEquals("https://example.org/lamp", p.styles.single { p.text.substring(it.start, it.end) == "The" }.href)
        // Kindle counts a face as one letter, Java as two
        val piece = paras.first { it.text == KfxFiles.PIECE }
        assertEquals("slanted", piece.styles.single { it.italic }.let { piece.text.substring(it.start, it.end) })
        assertTrue(paras.first { it.text.startsWith("1. The lamp") }.let { it.center && it.styles.any { s -> s.bold } })
        if (pictures) {
            assertArrayEquals(KindleFiles.png, b.resource(b.cover!!))
            assertEquals(1, b.chapters[0].blocks.count { it is Picture && b.resource(it.src) != null })
        } else assertTrue("a picture that isn't there leaves its words", paras.any { it.text == "A lamp" })
        assertEquals(listOf("i", "1"), b.pages.map { it.label })
        // every Kindle location begins where the book says it does
        assertEquals(KfxFiles.locations.size, b.locations.size)
        for ((i, m) in b.locations.withIndex()) {
            assertEquals("${i + 1}", m.label)
            val (eid, off) = KfxFiles.locations[i]
            val w = KfxFiles.wordsOf(eid)
            val at = b.chapters[m.chapter].text.substring(m.offset)
            if (w == null) assertTrue("location ${i + 1} stands at the picture", !pictures || at.startsWith("\uFFFC")) else assertTrue("location ${i + 1}: ${at.take(30)}", at.startsWith(w.substring(off).take(40)))
        }
    }

    @Test fun `a KFX book in one file`() = read("The Keeper.kfx", KfxFiles.book()) { whole(it) }
    @Test fun `named as Kindle for PC names it`() { assertEquals(BookKind.KFX, BookFiles.kind(KindleFiles.file("B00MADEUP0_EBOK.azw", KfxFiles.book()), "B00MADEUP0_EBOK.azw")) }

    @Test fun `a Kindle download folder's files, put together`() {
        val (main, res, md) = KfxFiles.parts()
        val all = listOf("My Kindle Content/B00X_EBOK/B00X_EBOK.azw", "My Kindle Content/B00X_EBOK/B00X_EBOK.azw.res", "My Kindle Content/B00X_EBOK/B00X_EBOK.azw.md", "My Kindle Content/B00X_EBOK/B00X_EBOK.voucher",
            "My Kindle Content/B00Y_EBOK/B00Y_EBOK.azw.res", "documents/Lamps_B00Z.kfx", "documents/Lamps_B00Z.sdr/assets/metadata.kfx", "documents/Lamps_B00Z.sdr/assets/attachables/a1.kfx", "documents/Lamps_B00Z.sdr/Lamps_B00Z.yjr", "documents/notes.md")
        assertEquals(listOf("My Kindle Content/B00X_EBOK/B00X_EBOK.azw.md", "My Kindle Content/B00X_EBOK/B00X_EBOK.azw.res"), KindleParts.sides(all[0], all))
        assertEquals(listOf("documents/Lamps_B00Z.sdr/assets/attachables/a1.kfx", "documents/Lamps_B00Z.sdr/assets/metadata.kfx"), KindleParts.sides("documents/Lamps_B00Z.kfx", all))
        assertEquals(emptyList<String>(), KindleParts.sides("documents/notes.md", all))
        assertEquals(listOf(false, true, true, true, true, false, true, true, true, false), all.map { KindleParts.isSide(it) })
        fun packed() = ByteArrayOutputStream().also { o -> KindleParts.pack(o, listOf("B00X_EBOK.azw" to { main.inputStream() }, "B00X_EBOK.azw.md" to { md.inputStream() }, "B00X_EBOK.azw.res" to { res.inputStream() })) }.toByteArray()
        assertArrayEquals("the same files make the same book file", packed(), packed())
        read("B00X_EBOK.kfx-zip", packed()) { whole(it) }
        // a zip someone else made of them, under any name inside
        read("book.kfx-zip", zip("a/x.kfx" to res, "a/y.kfx" to main, "a/z.kfx" to md, "a/readme.txt" to "hello".toByteArray())) { whole(it) }
        // the book's own file alone: the words are all there, named by its file, the pictures said to be missing
        read("Keeper_s_Book.azw", main) { b -> assertEquals("Keeper s Book", b.title); whole(b, pictures = false, names = false) }
        // a side file alone is no book, and is not kept as one
        for (side in listOf(res, md)) fails("B00X_EBOK.azw.res", side).let { assertTrue(it.message!!.contains("beside a book")); assertFalse(it.keep) }
        // the door: a zip of the folder is one book
        val piece = KindleIntake.read("kindle.zip", zip("B00X_EBOK/B00X_EBOK.azw" to main, "B00X_EBOK/B00X_EBOK.azw.res" to res, "B00X_EBOK/B00X_EBOK.azw.md" to md)).single()
        assertEquals(KindleIntake.Format.BOOK, piece.format); assertEquals("kindle.kfx-zip", piece.name)
        read(piece.name, piece.bytes) { whole(it) }
    }

    @Test fun `a locked book is said to be locked, and nothing of it is read`() {
        val (main, res, md) = KfxFiles.parts()
        for (b in listOf(KfxFiles.locked, KfxFiles.book(drm = 1), KfxFiles.book(pieceDrm = 2), zip("x.azw" to KfxFiles.locked, "x.azw.md" to md, "x.azw.res" to res), zip("x.azw" to main, "x.azw.res" to KfxFiles.locked))) {
            val e = fails(if (b[0] == 'P'.code.toByte()) "a.kfx-zip" else "a.azw", b)
            assertEquals(BookFiles.LOCKED, e.message); assertFalse(e.keep)
            assertTrue(e.message!!.contains("DRM") && e.message!!.contains("opens no locks") && e.message!!.contains("unplaced"))
        }
    }

    @Test fun `what it can't read is said honestly, and the file is kept`() {
        for (b in listOf("CONT\u0002\u0000xx".toByteArray(Charsets.ISO_8859_1), KfxFiles.build(emptyList(), version = 7).bytes, KfxFiles.build(emptyList(), packing = 1).bytes,
            KfxFiles.container(listOf(KfxFiles.Frag("$260", "s", mapOf("$141" to listOf(mapOf("$176" to KfxFiles.S("nowhere")))))))) ) {
            val e = fails("a.kfx", b)
            assertTrue(e.message, e.keep && e.message!!.contains("proven only on files made for its own tests") && e.message!!.contains("stays in your library"))
        }
    }

    @Test(timeout = 240_000) fun `cut off, scrambled, or lying about itself, it fails cleanly`() {
        val good = KfxFiles.built()
        val r = java.util.Random(11)
        fun tryIt(b: ByteArray, name: String = "a.kfx") { try { read(name, b) { e -> e.chapters.map { it.text }; e.toc; e.locations } } catch (e: BookException) { assertTrue(e.message!!.isNotBlank()) } }
        repeat(250) { tryIt(good.bytes.copyOf(1 + r.nextInt(good.bytes.size - 1))) }
        repeat(600) { tryIt(good.bytes.copyOf().also { x -> repeat(1 + r.nextInt(6)) { x[4 + r.nextInt(x.size - 4)] = r.nextInt(256).toByte() } }) }
        // the header and the index scrambled on purpose (most of the file is words, where a changed byte changes nothing)
        repeat(1500) { tryIt(good.bytes.copyOf().also { x -> repeat(1 + r.nextInt(3)) { x[4 + r.nextInt(good.headerLen - 4)] = r.nextInt(256).toByte() } }) }
        fun put(b: ByteArray, at: Int, v: Long, n: Int) { for (i in 0 until n) b[at + i] = (v shr (8 * i)).toByte() }
        // sizes that lie: a piece longer than the file, one starting past its end, a header as long as can be said
        for ((at, v, n) in listOf(Triple(good.indexAt + 16, Long.MAX_VALUE, 8), Triple(good.indexAt + 16, 1L shl 40, 8), Triple(good.indexAt + 8, -1L, 8), Triple(good.indexAt + 8, 1L shl 62, 8), Triple(6, 0xFFFFFFFFL, 4), Triple(10, 0xFFFFFFF0L, 4), Triple(14, 0xFFFFFFFFL, 4)))
            assertTrue(fails("a.kfx", good.bytes.copyOf().also { put(it, at, v, n) }).keep)
        // Ion that lies: a list said to be 2^60 long, a string longer than its file, nesting without end
        val huge = KfxFiles.Raw(byteArrayOf(0xBE.toByte()) + KfxFiles.varUInt(1L shl 60) + ByteArray(8))
        val long = KfxFiles.Raw(byteArrayOf(0x8E.toByte()) + KfxFiles.varUInt(1L shl 33) + "abc".toByteArray())
        var deep = ByteArray(0); repeat(20_000) { deep = KfxFiles.td(11, deep) }
        for (raw in listOf(huge, long, KfxFiles.Raw(deep), KfxFiles.Raw(KfxFiles.td(11, ByteArray(4_000_000) { 0xB0.toByte() })), KfxFiles.Raw(byteArrayOf(0xEE.toByte(), 0x81.toByte(), 0x81.toByte()))))
            assertTrue(fails("a.kfx", KfxFiles.with(KfxFiles.Frag("$145", "lie", raw))).keep)
        // pieces that hold themselves, and pieces nested ten thousand deep: the book that is there still opens
        val S = KfxFiles::S
        fun node(child: String) = mapOf("$155" to 9000, "$159" to S("$270"), "$146" to listOf(S(child)))
        read("a.kfx", KfxFiles.with(KfxFiles.Frag("$608", "st1", node("st1")))) { assertEquals(2, it.chapters.size) }
        read("a.kfx", KfxFiles.with(*Array(3000) { i -> KfxFiles.Frag("$608", if (i == 0) "st1" else "deep$i", node("deep${i + 1}")) })) { assertEquals(2, it.chapters.size) }
        // a hundred thousand contents and locations that point nowhere
        read("a.kfx", KfxFiles.with(KfxFiles.Frag("$550", "more", listOf(mapOf("$182" to List(100_000) { mapOf("$155" to it + 50_000, "$143" to Long.MAX_VALUE) }))))) { assertEquals(2, it.chapters.size) }
        // the same large piece listed over and over: stopped by how much is read in all, not by time
        val big = KfxFiles.build(listOf(KfxFiles.Frag("$145", "c", mapOf("$146" to List(40) { "x".repeat(60_000) }))))
        val one = big.bytes.copyOfRange(big.indexAt, big.indexAt + 24)
        val many = 2000
        val idx = ByteArray(24 * many) { one[it % 24] }
        // a new container around that one piece, its index 2000 lines of the same
        val t = KfxFiles.Table()
        val infoBody = KfxFiles.ion(mapOf("$410" to 0, "$411" to 0, "$413" to 18, "$414" to idx.size, "$416" to 0), t)
        val info = byteArrayOf(0xE0.toByte(), 1, 0, 0xEA.toByte()) + infoBody
        val headerLen = 18 + idx.size + info.size
        val head = "CONT".toByteArray() + byteArrayOf(2, 0) + ByteArray(4) { (headerLen shr (8 * it)).toByte() } + ByteArray(4) { ((18 + idx.size) shr (8 * it)).toByte() } + ByteArray(4) { (info.size shr (8 * it)).toByte() }
        val e = fails("a.kfx", head + idx + info + big.bytes.copyOfRange(big.headerLen, big.bytes.size))
        assertTrue(e.message, e.message!!.contains("too large") || e.keep)
    }

    @Test fun `Kindle's highlights go where their locations say`() = read("a.kfx", KfxFiles.book()) { b ->
        val text = b.bookText()
        fun loc(eid: Int, word: String) = KfxFiles.locations.indexOfLast { (e, o) -> e == eid && o <= KfxFiles.wordsOf(eid)!!.indexOf(word) } + 1
        val first = loc(106, KfxFiles.REPEATED); val second = loc(202, KfxFiles.REPEATED)
        // the same words stand twice in the book: only the location tells them apart
        val clips = listOf(
            KindleClip(Kind.HIGHLIGHT, KfxFiles.REPEATED, locStart = second, source = "kindle-clippings", seq = 0),
            KindleClip(Kind.HIGHLIGHT, KfxFiles.REPEATED, locStart = first, source = "kindle-clippings", seq = 1),
            KindleClip(Kind.BOOKMARK, "", locStart = loc(202, "number 2040"), source = "kindle-clippings", seq = 2),
        )
        val rows = Placer.place(text, KindleBook("The Keeper's Book", "Ada Example", clips), "id")
        assertEquals(listOf(Placement.PLACED, Placement.PLACED, Placement.PLACED), rows.map { it.placement })
        assertEquals(listOf(1, 0, 1), rows.map { it.anchor!!.chapter })
        for (r in rows.take(2)) assertEquals(KfxFiles.REPEATED, b.chapters[r.anchor!!.chapter].text.substring(r.anchor!!.start, r.anchor!!.end))
        val mark = rows[2].anchor!!
        val want = b.chapters[1].text.indexOf("number 2040")
        assertTrue("the bookmark is within its location (${mark.start} for $want)", mark.start <= want && want - mark.start < 130)
        // highlights of another edition (their locations are another book's) are still found by their words
        val other = Placer.place(text, KindleBook("x", "y", listOf(
            KindleClip(Kind.HIGHLIGHT, "The lamp was lit, and the caf\u00e9 closed.", locStart = 5000, source = "kindle-clippings", seq = 0),
            KindleClip(Kind.HIGHLIGHT, "1. The lamp is made up.", locStart = 9000, source = "kindle-clippings", seq = 1))), "id")
        assertTrue(other.all { it.placement == Placement.PLACED })
    }

    /** The made-up Kindle files the desktop's scene test keeps (eubooks-desktop/src/test/resources/kindle): written there when EUBOOKS_FIXTURES names the folder. */
    @Test fun `the made-up files for the desktop's test`() {
        val dir = File(System.getenv("EUBOOKS_FIXTURES") ?: return).apply { mkdirs() }
        val (main, res, md) = KfxFiles.parts()
        File(dir, "B00MADEUP0_EBOK.azw").writeBytes(main); File(dir, "B00MADEUP0_EBOK.azw.res").writeBytes(res); File(dir, "B00MADEUP0_EBOK.azw.md").writeBytes(md)
        File(dir, "locked.azw").writeBytes(KfxFiles.locked); File(dir, "strange.kfx").writeBytes(KfxFiles.build(emptyList(), version = 7).bytes)
    }

    @Test fun `Ion as its specification writes it`() {
        fun one(vararg b: Int) = IonReader(ByteArray(b.size) { b[it].toByte() }) { "$$it" }.top()
        assertEquals(listOf(0L, 255L, -1L, 65536L), one(0x20, 0x21, 0xFF, 0x31, 0x01, 0x23, 0x01, 0x00, 0x00))
        assertEquals(listOf(null, false, true, null, null), one(0x0F, 0x10, 0x11, 0x1F, 0x8F))
        assertEquals(listOf("caf\u00e9", Sym("$4"), Sym("$300")), one(0x85, 'c'.code, 'a'.code, 'f'.code, 0xC3, 0xA9, 0x71, 0x04, 0x72, 0x01, 0x2C))
        assertEquals(listOf(1.5, 0.0, 2.5), one(0x44, 0x3F, 0xC0, 0x00, 0x00, 0x40, 0x52, 0xC1, 0x19))          // a float, 0e0, the decimal 25 × 10⁻¹
        // the version mark, padding, a list, a struct (plain and "sorted" with its length after), an annotated value
        assertEquals(listOf(listOf(1L, "a"), mapOf("$10" to 2L), mapOf("$10" to 3L), 7L),
            one(0xE0, 0x01, 0x00, 0xEA, 0x02, 0xAA, 0xBB, 0xB4, 0x21, 0x01, 0x81, 'a'.code, 0xD3, 0x8A, 0x21, 0x02, 0xD1, 0x83, 0x8A, 0x21, 0x03, 0xE4, 0x81, 0x83, 0x21, 0x07))
        // a length of two bytes
        assertEquals(200, (one(0x8E, 0x01, 0xC8, *IntArray(200) { 'x'.code }).single() as String).length)
        for (bad in listOf(intArrayOf(0x85, 'a'.code), intArrayOf(0xBE, 0x7F, 0x7F, 0x7F, 0x7F, 0x7F, 0x7F, 0x7F, 0x7F, 0x7F, 0x7F), intArrayOf(0xF0), intArrayOf(0x13)))
            try { one(*bad); fail("read") } catch (e: IonException) { }
    }
}
