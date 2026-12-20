package com.eumeter.eubooks.desktop

import com.eumeter.eubooks.core.BookFiles
import com.eumeter.eubooks.core.Epub
import com.eumeter.eubooks.core.Para
import com.eumeter.eubooks.core.Picture
import com.eumeter.eubooks.core.Rule as Line
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Files of the tester's own choosing, opened and written out as plain words: EUBOOKS_TRY=<folder in, "out" made in it>. */
class BookFilesTest {
    @Test fun `a folder of files, as the reader would have them`() {
        val dir = System.getenv("EUBOOKS_TRY")?.let(::File); assumeTrue(dir != null)
        val out = File(dir, "out").apply { mkdirs() }
        for (f in dir!!.listFiles()!!.filter { it.isFile && BookFiles.named(it.name) }.sortedBy { it.name }) {
            val t = System.nanoTime(); val e = File(out, f.name + ".epub")
            val err = runCatching { BookFiles.convert(f, f.name, e, DeskPdf) }.exceptionOrNull()
            if (err != null) { File(out, f.name + ".words").writeText("FAILED ${err.stackTraceToString()}"); continue }
            val ms = (System.nanoTime() - t) / 1_000_000
            Epub.open(e).use { b ->
                File(out, f.name + ".words").writeText(buildString {
                    append("$ms ms; title=${b.title}; by=${b.authors}; lang=${b.language}; cover=${b.cover}; fixed=${b.fixed}; pages=${b.pages.size}\n")
                    for (x in b.toc) append("  ".repeat(x.depth)).append("- ${x.title} → ${x.chapter}:${x.offset}  «${b.chapters[x.chapter].text.drop(x.offset).take(30).replace('\n', '|')}»\n")
                    for ((i, c) in b.chapters.withIndex()) { append("\n=== $i ${c.href}\n"); for (x in c.blocks) append(when (x) {
                        is Para -> "[${x.kind}${if (x.center) " center" else ""}${if (x.marker.isNotEmpty()) " ${x.marker}" else ""}] " + marked(x) + "\n"; is Picture -> "[PICTURE ${x.src} ${b.resource(x.src)?.size}]\n"; Line -> "[RULE]\n" }) }
                    append(b.pages.joinToString(" ", "\nPAGES ") { "${it.label}@${it.chapter}:${it.offset}" })
                })
            }
        }
    }
    private fun marked(p: Para): String { val ins = p.styles.flatMap { s -> val m = (if (s.bold) "*" else "") + (if (s.italic) "/" else "") + (if (s.sup) "^" else "") + (if (s.href != null) "@" else ""); listOf(s.start to m, s.end to m) }.sortedByDescending { it.first }
        val sb = StringBuilder(p.text); for ((at, m) in ins) sb.insert(at, m); return sb.toString() }
}
