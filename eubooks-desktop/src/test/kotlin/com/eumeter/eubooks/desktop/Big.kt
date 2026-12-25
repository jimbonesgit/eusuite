package com.eumeter.eubooks.desktop

import com.eumeter.eubooks.Store
import com.eumeter.eubooks.core.Anchor
import com.eumeter.eubooks.core.Annotation
import com.eumeter.eubooks.core.Epub
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.Placement
import java.io.File

/**
 * A BIG MADE-UP LIBRARY, for walking eubooks as a person with years of books would: hundreds of books with invented
 * titles and authors (some named badly, as converters leave them), thousands of highlights and notes over them. Nothing
 * here is anyone's: the words are put together from the lists below, the same every run.
 */
internal object Big {
    private val FIRST = listOf("Mara", "Tom", "Ines", "Kofi", "Yuki", "Anders", "Leila", "Piotr", "Niamh", "Ravi", "Sofia", "Emeka", "Hana", "Luc", "Greta", "Omar", "Tessa", "Joon", "Aino", "Mateo")
    private val LAST = listOf("Venn", "Reed", "Okafor", "Lindqvist", "Marchetti", "Tanaka", "Hollis", "Baptiste", "Kowalski", "Farrow", "Nakamura", "Ortega", "Whitlock", "Sorensen", "Adeyemi", "Castellan", "Brandt", "Iyer", "Moreau", "Quill")
    private val THINGS = listOf("Salt", "Glass", "Harbour", "Orchard", "Lantern", "Winter", "River", "Clockmaker", "Map", "Garden", "Archive", "Tide", "Mountain", "Letter", "Bridge", "Signal", "Meadow", "Engine", "Island", "Ledger")
    private val SHAPES = listOf("The %s Road", "A History of the %s", "%s and Ash", "The Last %s", "Notes on the %s", "%s in Seven Parts", "The %s Keeper's Daughter", "Beyond the %s", "How the %s Works", "The Quiet %s",
        "%s: A Life", "Letters from the %s", "The %s Problem", "Small %s, Large World", "Under the %s")
    private val SENTENCES = listOf(
        "The road to the works ran along the grey shore for nine miles before it turned inland.",
        "Nobody who had seen the harbour in winter believed the stories told of it in summer.",
        "She kept the ledger in a drawer that had not been locked since her father's time.",
        "What the engine could not do in a day, forty men had once done in a week.",
        "It is easier to draw a map of a place than to say why anyone lives there.",
        "The lantern was lit at four, an hour before it was needed, out of habit and not out of fear.",
        "He had measured the tide every morning for thirty years and trusted it less each year.",
        "A garden is an argument with the weather that the gardener agrees to lose slowly.",
        "The letter said less than its envelope, which had been opened and closed again with care.",
        "There are bridges that are crossed and bridges that are only ever looked at.",
        "Glass remembers the heat that made it, and breaks along that memory.",
        "The archive held everything except the one paper everyone came to ask for.",
        "By the second winter the orchard had taught them what the first had only hinted at.",
        "A signal is a promise that somebody, somewhere, is still paying attention.",
        "The island was closer than it looked and further than it felt.")

    fun title(i: Int) = SHAPES[i % SHAPES.size].format(THINGS[(i * 7 + i / SHAPES.size) % THINGS.size]) + if (i >= SHAPES.size * THINGS.size / 2) ", Volume ${i / 150 + 2}" else ""
    fun author(i: Int) = FIRST[(i * 3) % FIRST.size] + " " + LAST[(i * 11 + i / 20) % LAST.size]
    fun sentence(book: Int, chapter: Int, p: Int) = SENTENCES[(book + chapter * 5 + p * 3) % SENTENCES.size] + " " + SENTENCES[(book * 2 + chapter + p * 7 + 1) % SENTENCES.size] + " (Book ${book + 1}, part $chapter, $p.)"

    /** [n] books in [lib]. Every ninth is named as converters leave them: "test", ALL CAPITALS, "Last, First", no author. */
    fun books(lib: File, n: Int) {
        for (i in 0 until n) {
            val (t, a) = when {
                i % 36 == 8 -> "test" to "test"
                i % 36 == 17 -> title(i).uppercase() to author(i)
                i % 36 == 26 -> title(i) to author(i).split(' ').let { "${it[1]}, ${it[0]}" }
                i % 36 == 35 -> title(i) to null
                else -> title(i) to author(i)
            }
            val f = File(lib, "book-%03d.epub".format(i))
            Made.epub(f, title = t.replace("&", "&amp;"), author = a, chapters = 3, paragraphs = 12, text = { c, p -> sentence(i, c, p) })
            f.setLastModified(1_760_000_000_000L + i * 3_600_000L)
        }
    }

    /** About [perBook] highlights in each of the first [books] books, some with notes, in the four colours; a few bookmarks. Returns how many. */
    fun highlights(store: Store, books: Int, perBook: Int, first: Boolean = false): Int {
        var n = 0
        val colours = listOf("yellow", "blue", "pink", "orange")
        // ([first]: the books the shelf shows first, so a test can press one without looking for it)
        for (b in (if (first) store.shelf() else store.shelf().sortedBy { it.file.name }).take(books)) {
            val ready = store.ready(b)
            val texts = Epub.open(ready.read!!).use { e -> e.chapters.map { it.text } }
            for (k in 0 until perBook) {
                val c = k % texts.size; val text = texts[c]
                val s = text.indexOf(". ", (k * 97) % (text.length - 200)).let { if (it < 0) 0 else it + 2 }
                val e = text.indexOf('.', s + 20).let { if (it < 0) minOf(text.length, s + 80) else it + 1 }
                val bookmark = k % 23 == 22
                store.write(Annotation(uid = "big-${b.id.take(8)}-$k", book = b.id, kind = if (bookmark) Kind.BOOKMARK else Kind.HIGHLIGHT,
                    anchor = if (bookmark) Anchor("", chapter = c, start = s, end = s) else Anchor.of(c, text, s, e), placement = Placement.PLACED,
                    quote = text.substring(s, e), colour = colours[(k + n) % 4], note = if (k % 6 == 5) "Compare with what part ${c + 1} says of the same thing." else "", source = "eubooks"))
                n++
            }
        }
        return n
    }
}
