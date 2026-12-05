package com.eumeter.eubooks.core

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** A book-sized text (~1 MB, 40 chapters) and 300 highlights, a third of them in another edition's wording. */
class PlaceScaleTest {
    @Test fun aWholeBookPlacesInReasonableTime() {
        val rnd = Random(7)
        val words = listOf("river", "stone", "light", "window", "letter", "morning", "garden", "silence", "road", "winter",
            "voice", "table", "promise", "harbour", "candle", "mirror", "field", "brother", "music", "shadow")
        fun sentence() = (1..(8 + rnd.nextInt(12))).joinToString(" ") { words[rnd.nextInt(words.size)] }.replaceFirstChar { it.uppercase() } + "."
        val chapters = (0 until 40).map { (0 until 180).joinToString(" ") { sentence() } }
        val book = BookText(chapters)
        var before = 0
        val clips = mutableListOf<KindleClip>()
        val starts = IntArray(chapters.size).also { a -> for (i in chapters.indices) { a[i] = before; before += Fold.fold(chapters[i]).length + 1 } }
        repeat(300) { n ->
            val c = rnd.nextInt(chapters.size)
            val text = chapters[c]
            val s = rnd.nextInt(text.length - 400)
            val from = text.indexOf(' ', s) + 1
            val to = text.indexOf('.', from + 60) + 1
            var quote = text.substring(from, to)
            if (n % 3 == 0) quote = quote.replaceFirst(" ", " the ")  // another edition's wording
            val loc = 25 + (starts[c] + Fold.fold(text).text.indexOf(Fold.key(text.substring(from, to)))) / 140
            clips += KindleClip(Kind.HIGHLIGHT, quote, locStart = loc, locEnd = loc + 2, source = MyClippings.SOURCE, seq = n)
        }
        val t0 = System.nanoTime()
        val rows = Placer.place(book, KindleBook("B", "", clips), "b")
        val ms = (System.nanoTime() - t0) / 1_000_000
        val placed = rows.count { it.placement != Placement.UNPLACED }
        println("eubooks placer: ${book.all.length} chars, ${clips.size} highlights, $placed placed in $ms ms; " +
            rows.groupingBy { it.placement }.eachCount())
        assertTrue("placed $placed of ${clips.size}", placed >= 295)
        assertTrue("took $ms ms", ms < 30_000)
    }
}
