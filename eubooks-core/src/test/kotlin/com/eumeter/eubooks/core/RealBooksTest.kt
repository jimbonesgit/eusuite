package com.eumeter.eubooks.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Real books, read-only, only when asked for: EUBOOKS_REAL_DIR=<folder> runs every EPUB in it
 * through the reader and prints what came out (chapters, contents, blocks, a sample, timing).
 * Skipped otherwise; nothing here is part of the ordinary run.
 */
class RealBooksTest {
    @Test fun readEveryEpubInTheFolder() {
        val dir = System.getenv("EUBOOKS_REAL_DIR")?.let { File(it) }
        assumeTrue(dir != null && dir.isDirectory)
        for (f in dir!!.listFiles { x -> x.name.endsWith(".epub", true) }!!.sortedBy { it.name }) {
            val t0 = System.nanoTime()
            try {
                Epub.open(f).use { b ->
                    var blocks = 0; var chars = 0; var pics = 0; var missing = 0
                    for (c in b.chapters) {
                        blocks += c.blocks.size; chars += c.text.length
                        for (p in c.blocks.filterIsInstance<Picture>()) { pics++; if (b.resource(p.src) == null) missing++ }
                    }
                    val ms = (System.nanoTime() - t0) / 1_000_000
                    val sample = b.chapters.map { it.text }.firstOrNull { it.length > 400 }?.substring(0, 300)?.replace('\n', '¶')
                    println("BOOK ${f.name.take(60)}\n  title='${b.title}' authors=${b.authors} lang=${b.language} cover=${b.cover}\n" +
                        "  chapters=${b.chapters.size} toc=${b.toc.size} (first: ${b.toc.take(4).map { it.title }}) blocks=$blocks chars=$chars pictures=$pics missing=$missing in $ms ms\n" +
                        "  sample: $sample")
                }
            } catch (e: Exception) {
                println("BOOK ${f.name.take(60)} FAILED: $e")
                throw e
            }
        }
    }
}
