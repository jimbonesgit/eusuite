package com.eumeter.eubooks.desktop

import com.eumeter.eubooks.core.BookFiles
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * The book eubooks makes of a PDF, as a person sees it: every PDF in EUBOOKS_PDFS is made into a book, opened as any
 * book is, and its first pages and its contents are drawn to EUBOOKS_SHOTS/<name>-NN.png, to be looked at beside the
 * PDF's own pages. Not run unless asked for.
 */
class MadeBookLookTest {
    /** The letters of some pages as the PDF library gives them, row by row: EUBOOKS_ROWS=<file.pdf>:<page>,<page> (pages from 1), written beside the file. */
    @Test fun `the rows of a page`() {
        val ask = System.getenv("EUBOOKS_ROWS"); assumeTrue(ask != null)
        val f = File(ask!!.substringBeforeLast(':')); val out = StringBuilder()
        DeskPdf.open(f).use { pdf ->
            out.append("pages=${pdf.pageCount} outline=${pdf.outline.size} labels=${pdf.labels?.let { l -> l.take(40).joinToString(" ") + " … " + l.takeLast(3) }}\n")
            for (n in ask.substringAfterLast(':').split(',').map { it.trim().toInt() }) {
                val p = pdf.page(n - 1)
                out.append("\n=== page $n  ${p.width}x${p.height} turned=${p.turned} images=${p.images.joinToString { "(${it.x.toInt()},${it.y.toInt()} ${it.w.toInt()}x${it.h.toInt()})" }}\n")
                for ((y, row) in p.glyphs.filter { it.text.isNotBlank() }.groupBy { Math.round(it.y) }.toSortedMap()) {
                    val r = row.sortedBy { it.x }; val sb = StringBuilder(); var last: com.eumeter.eubooks.core.Glyph? = null
                    for (g in r) { val l = last; if (l != null) { val gap = g.x - (l.x + l.w); if (gap > g.size * 1.1f) sb.append("  ¦  ") else if (gap > g.size * 0.16f) sb.append(' ') }; sb.append(g.text); last = g }
                    val sizes = r.groupingBy { it.size }.eachCount().entries.sortedByDescending { it.value }.take(2).joinToString("/") { "%.1f".format(it.key) }
                    out.append("y=%4d x=%5.1f..%5.1f sz=%-9s %s%s%s | %s\n".format(y, r.first().x, r.last().x + r.last().w, sizes, if (r.count { it.bold } > r.size / 2) "B" else "-", if (r.count { it.italic } > r.size / 2) "I" else "-", if (r.count { it.mono } > r.size / 2) "M" else "-", sb))
                }
            }
        }
        File(f.parentFile, f.name + ".rows").writeText(out.toString())
    }
    @Test fun `the made book, page by page`() {
        val dir = System.getenv("EUBOOKS_PDFS")?.let(::File); assumeTrue(dir != null && System.getenv("EUBOOKS_SHOTS") != null)
        val turns = System.getenv("EUBOOKS_TURNS")?.toIntOrNull() ?: 14
        for (f in dir!!.listFiles()!!.filter { it.name.endsWith(".pdf") }.sortedBy { it.name }) {
            val name = f.name.removeSuffix(".pdf")
            val made = File(System.getProperty("java.io.tmpdir"), "$name.epub")
            if (runCatching { BookFiles.convert(f, f.name, made, DeskPdf) }.isFailure) continue
            Stage(w = 620, h = 900) { lib -> made.copyTo(File(lib, "$name.epub")) }.use {
                store.chooseHinted(); pump(60)
                val id = store.shelf().single().id
                click(60f, 150f)
                until("the book is open") { store.myPlace(id) != null }
                pump(120)
                if (has("Contents")) { press("Contents"); pump(40); shot("$name-contents"); key(androidx.compose.ui.input.key.Key.Escape) }
                if (has("Contents")) { click(w / 2f, h / 2f); pump(30) }
                for (i in 0 until turns) { shot("$name-%02d".format(i)); click(w - 30f, h / 2f, wait = 70) }
            }
            // and at the printed pages named in EUBOOKS_AT ("xi,104,560"): two screens from each
            val at = com.eumeter.eubooks.core.Epub.open(made).use { b -> System.getenv("EUBOOKS_AT").orEmpty().split(',').mapNotNull { l -> b.pages.firstOrNull { it.label == l.trim() } } }
            for (pl in at) Stage(w = 620, h = 900) { lib -> made.copyTo(File(lib, "$name.epub")) }.use {
                store.chooseHinted(); pump(60)
                val id = store.shelf().single().id
                store.savePlace(id, pl.chapter, pl.offset, 0)
                click(60f, 150f); pump(160)
                if (has("Contents")) { click(w / 2f, h / 2f); pump(30) }
                for (i in 0 until 2) { shot("$name-p${pl.label}-$i"); click(w - 30f, h / 2f, wait = 70) }
            }
            made.delete()
        }
    }
}
