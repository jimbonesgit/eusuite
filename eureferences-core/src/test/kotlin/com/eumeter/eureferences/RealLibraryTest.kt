package com.eumeter.eureferences

import org.junit.Assume.assumeTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Random

/**
 * The rules against a real library, which is never in the repo: EUREF_LIBRARY names a CSL-JSON file (Zotero's own
 * export, or what its local API gives), and without it nothing here runs. What went wrong is written beside that file,
 * in `out/`, never printed: the works are somebody's. The one hard rule is that NOTHING IS EVER TIED TO A WRONG WORK.
 */
class RealLibraryTest {
    private val path = System.getenv("EUREF_LIBRARY")
    private lateinit var out: File
    private lateinit var lib: ListLibrary
    private lateinit var items: List<*>
    private val styles = Style.entries

    @Before fun read() {
        assumeTrue(path != null && File(path).exists())
        out = File(File(path).parentFile, "out").apply { mkdirs() }
        items = CslJson.items(File(path).readText()); lib = ListLibrary.ofCsl(items)
    }

    private fun say(name: String, figures: String, wrong: List<String>) {
        File(out, "$name.txt").writeText(wrong.joinToString("\n"))
        File(out, "figures.txt").appendText("$name: $figures\n")
    }
    private inline fun <T> timed(b: () -> T): Pair<T, Long> { val t = System.nanoTime(); val r = b(); return r to (System.nanoTime() - t) / 1_000_000 }

    @Test fun readAndWrittenBackTheSame() {
        val works = lib.works(); val wrong = ArrayList<String>()
        val again = CslJson.parse(CslJson.write(works))
        works.zip(again).forEach { (a, b) -> if (a != b) wrong += "$a\n  -> $b" }
        val bib = BibTex.parse(BibTex.write(works)); val bibWrong = ArrayList<String>()
        works.zip(bib).forEach { (a, b) -> if (a.copy(key = "", type = a.kind()) != b.copy(key = "", type = b.kind())) bibWrong += "$a\n  -> $b" }
        say("csl", "${works.size} works, ${wrong.size} differ", wrong); say("bibtex", "${bib.size} back, ${bibWrong.size} differ", bibWrong)
        assertEquals(works.size, bib.size); assertEquals(0, wrong.size)
    }

    /** Each work cited as each style cites it, alone in a sentence, against the whole library. */
    @Test fun eachCitationFindsItsWorkOrSaysWhyNot() {
        for (style in styles.filter { !it.numeric && it != Style.MLA }) {
            var found = 0; var unread = 0; val none = ArrayList<String>(); val wrong = ArrayList<String>()
            val works = lib.works().filter { it.year != null && it.authors.isNotEmpty() }
            val (_, ms) = timed {
                for (batch in works.chunked(400)) {
                    val shown = batch.map { Formatter.bracket(listOf(Formatter.inText(it, style)), style) }
                    val text = shown.joinToString("\n") { "It was seen $it." }
                    val meant = Meant(text, lib); var at = 0
                    batch.forEachIndexed { i, w ->
                        val from = at + "It was seen ".length; at = from + shown[i].length + 2
                        val c = meant.report.citations.firstOrNull { it.start < from + shown[i].length && it.end > from }
                        val f = c?.refs?.singleOrNull()?.let { meant.found[it] }
                        when {
                            c == null -> { unread++; none += "UNREAD ${shown[i]}" }
                            f == null -> none += "NONE ${shown[i]} | ${w.label()}"
                            f.work == w || Works.same(f.work, w, 0.95) -> found++
                            else -> wrong += "${shown[i]} | ${w.label()} -> ${f.work.label()} [${f.note}]"
                        }
                    }
                }
            }
            say("cite-$style", "${works.size} cited: $found found, ${none.size} left open ($unread not read), ${wrong.size} WRONG, $ms ms", wrong + none)
        }
    }

    /** Our own entries read back by the list reader, and tied to the library. */
    @Test fun eachEntryIsReadBack() {
        val some = lib.works().filter { it.year != null && it.authors.isNotEmpty() }.shuffled(Random(7)).take(600)
        for (style in styles) {
            var found = 0; val none = ArrayList<String>(); val wrong = ArrayList<String>()
            val (_, ms) = timed {
                for (batch in some.chunked(200)) {
                    val list = batch.mapIndexed { i, w -> Formatter.entry(w, style, if (style.numeric) i + 1 else null) }
                    val meant = Meant("Text.\n\nReferences\n" + list.joinToString("\n") + "\n", lib)
                    if (meant.report.entries.size != batch.size) none += "COUNT ${meant.report.entries.size} of ${batch.size}"
                    else meant.report.entries.forEachIndexed { i, e -> val w = meant.libraryWork(e)
                        if (w == null) none += "${list[i]}\n  read as ${e.work}" else if (w == batch[i] || Works.same(w, batch[i], 0.95)) found++ else wrong += "${list[i]}\n  -> ${w.label()}" }
                }
            }
            say("entry-$style", "${some.size} entries: $found found, ${none.size} open, ${wrong.size} WRONG, $ms ms", wrong + none)
        }
    }

    /** A manuscript of 300 citations of these works: typed, made live, and through every style and back. */
    @Test fun aWholeManuscript() {
        val r = Random(11); val w = lib.works().filter { it.year != null && it.authors.isNotEmpty() && it.title.isNotEmpty() }.shuffled(r).take(180)
        val xml = StringBuilder(); fun p(s: String) { xml.append("<w:p><w:r><w:t xml:space=\"preserve\">").append(Xml.escaped(s)).append("</w:t></w:r></w:p>") }
        for (i in 0 until 300) { val a = w[i % w.size]; val b = w[r.nextInt(w.size)]
            p(when (i % 3) { 0 -> "Seen before (${Formatter.inText(a, Style.APA7)})."; 1 -> "Seen twice (${Formatter.inText(a, Style.APA7)}; ${Formatter.inText(b, Style.APA7)}) and more."; else -> "As ${Formatter.narrative(a, Style.APA7)} wrote." }) }
        p("References"); w.sortedBy(Formatter::sortKey).forEach { p(Formatter.entry(it, Style.APA7)) }
        fun zip(x: String): ByteArray { val o = java.io.ByteArrayOutputStream(); java.util.zip.ZipOutputStream(o).use { z -> for ((n, d) in listOf("[Content_Types].xml" to "<Types></Types>", "_rels/.rels" to "<Relationships></Relationships>", "word/document.xml" to x)) { z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(d.toByteArray()); z.closeEntry() } }; return o.toByteArray() }
        val d = WordFile.read(zip("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>$xml</w:body></w:document>"))
        val (c, ms) = timed { d.linked(lib, Style.APA7) }
        assertEquals(d.text, c.file.text)
        say("manuscript", "${c.done} in $ms ms; ${c.left.size} left", c.left)
        val one = c.file.restyled(Style.APA7).file
        for (s in styles) { val (x, t) = timed { c.file.restyled(s) }; val back = x.file.restyled(Style.APA7).file
            say("restyle-$s", "${x.done} in $t ms; ${x.left.size} left; back to APA ${if (back.text == one.text) "the same" else "DIFFERENT"}", x.left) }
        assertTrue(c.file.citations.all { it.live != null })
    }

    /** Our entry and citation beside the ones Zotero itself writes (`bib-<style>.json`: item key to [entry, citation], HTML), where they were fetched. */
    @Test fun againstZoterosOwnWriting() {
        val names = mapOf(Style.APA7 to "apa", Style.HARVARD to "harvard-cite-them-right", Style.CHICAGO to "chicago-author-date", Style.VANCOUVER to "vancouver", Style.IEEE to "ieee", Style.MLA to "modern-language-association")
        fun plain(h: String) = h.replace(Regex("(?s)<span class=\"Z3988\".*?</span>"), "").replace(Regex("<[^>]+>"), "").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&").replace(Regex("\\s+"), " ").trim()
        fun level(s: String) = plain(s).replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"').replace('\u00a0', ' ')
        val byKey = items.indices.associate { i -> ZoteroAddress.key(Json.text(Json.obj(items[i])?.get("id"))) to lib.works()[i] }
        for ((style, n) in names) {
            val f = File(File(path).parentFile, "bib-$n.json"); if (!f.exists()) continue
            val entries = ArrayList<String>(); val cites = ArrayList<String>(); var seen = 0
            for ((k, v) in Json.obj(Json.parse(f.readText()))!!) {
                val w = byKey[k.toString()] ?: continue; val (bib, cite) = Json.list(v).map { Json.text(it) }; seen++
                val a = level(Formatter.entry(w, style, if (style.numeric) 1 else null)).replace(Regex("^(?:\\[1]|1\\.) ?"), ""); val b = level(bib).replace(Regex("^(?:\\[1]|1\\.) ?"), "")
                if (a != b) entries += "$a\n$b\n"
                if (!style.numeric) { val c = level(Formatter.bracket(listOf(Formatter.inText(w, style)), style)); if (c != level(cite)) cites += "$c\n${level(cite)}\n" }
            }
            say("zotero-entry-$style", "$seen seen, ${entries.size} differ", entries); if (!style.numeric) say("zotero-cite-$style", "$seen seen, ${cites.size} differ", cites)
        }
    }

    @Test fun theLibraryOfOurOwnTakesItAll() {
        val dir = java.nio.file.Files.createTempDirectory(out.toPath(), "shelf").toFile()
        try {
            val s = Shelf(dir) { f, t -> f.writeText(t) }
            val raw = items.map { i -> LiveField.strings(i as Map<*, *>) }
            val (b, ms) = timed { s.bringIn(raw, "2026-12-16T00:00:00Z") }
            val (again, ms2) = timed { Shelf(dir) { f, t -> f.writeText(t) }.bringIn(raw, "later") }
            val (_, ms3) = timed { Shelf(dir) { f, t -> f.writeText(t) } }
            val twins = raw.filter { i -> s.item(Json.text(i["id"])) == null }.map { Json.text(it["title"]) }
            say("shelf", "${b.words()} $ms ms; again: ${again.words()} $ms2 ms; opened in $ms3 ms", twins)
            assertEquals(0, again.added); assertEquals(0, again.updated)
        } finally { dir.deleteRecursively() }
    }
}
