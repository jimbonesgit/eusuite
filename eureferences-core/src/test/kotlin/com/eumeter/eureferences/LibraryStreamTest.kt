package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/** Files of any size, read as a stream (the fifth walk's 6): the same as held whole, and our own export of twenty thousand works in the memory a computer's program and a phone's have. Made-up works only. */
class LibraryStreamTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = "2026-12-25T10:00:00Z"
    private fun shelf(dir: File = tmp.newFolder()) = Shelf(dir) { f, t -> f.writeText(t) }

    private fun shown(g: Gathered) = Json.write(mapOf("works" to g.works.map { listOf(it.csl, it.key, it.folders, it.tags.map { t -> t.name }, it.notes.map { n -> n.text }, it.files.map { f -> f.path }, it.related) }, "folders" to g.folders.map { listOf(it.key, it.name, it.parent) }, "left" to g.left, "unread" to g.unread.toDouble(), "loose" to g.loose.map { it.note.text }))

    @Test fun aLargeFileOfEveryKindIsReadAsASmallOneIs() {
        val s = shelf(); s.bringIn(big(1500), now); val f = s.newFolder("Thesis").first; val g = s.newFolder("Chapter 1", f.id).first
        s.arrange { a -> a.copy(about = s.all().withIndex().associate { (i, x) -> x.id to About(if (i % 3 == 0) listOf(g.id) else emptyList(), listOf(Tag("t${i % 7}")), if (i % 5 == 0) listOf(Note("n$i", "Note $i\n\nin parts & more", now)) else emptyList(), if (i % 9 == 0) listOf(Linked("/made/up/$i.pdf", "")) else emptyList(), if (i % 11 == 0) listOf(s.all()[0].id) else emptyList()) }) }
        for (o in Out.entries) { val file = File(tmp.root, "lib." + o.ending); val text = s.export(o); file.writeText(text); assertTrue("$o ${file.length()}", file.length() > LibraryStream.SMALL); assertTrue(LibraryStream.streams(file))
            val (r, said) = LibraryStream.gathered(file); assertNull(said); assertEquals("$o", shown(Shelf.gathered(file.name, text)), shown(r)); assertEquals(1500, r.works.size) }
        // the same in Windows' writing, and with a mark at its beginning
        val file = File(tmp.root, "latin.bib"); val text = s.export(Out.BIBLATEX).replace("made-up", "fait à Évreux"); file.writeBytes(text.toByteArray(charset("windows-1252"))); val (r, said) = LibraryStream.gathered(file); assertTrue("$said", said!!.contains("Windows-1252")); assertEquals(shown(Shelf.gathered("latin.bib", text)), shown(r))
        file.writeText("\uFEFF" + s.export(Out.RIS)); val ris = File(tmp.root, "marked.ris"); file.renameTo(ris); assertEquals(1500, LibraryStream.gathered(ris).first.works.size)
    }

    @Test fun aLargeFileThatIsBrokenSaysTheLineAndGivesWhatStandsBefore() {
        val s = shelf(); s.bringIn(big(1500), now)
        val json = s.export(Out.CSL); val cut = json.length * 9 / 10; val f = File(tmp.root, "cut.json"); f.writeText(json.take(cut)); val whole = Shelf.gathered("cut.json", json.take(cut)); val g = LibraryStream.gathered(f).first
        assertEquals(whole.works.size, g.works.size); assertEquals(whole.left, g.left)
        val bib = s.export(Out.BIBLATEX); val at = bib.indexOf("\n}\n", bib.length * 3 / 4); val broken = bib.removeRange(at + 1, at + 2); val b = File(tmp.root, "broken.bib"); b.writeText(broken); assertEquals(shown(Shelf.gathered("broken.bib", broken)), shown(LibraryStream.gathered(b).first)); assertEquals(1, LibraryStream.gathered(b).first.unread)
        val rdf = s.export(Out.RDF); val r = File(tmp.root, "cut.rdf"); r.writeText(rdf.take(rdf.length * 9 / 10)); try { LibraryStream.gathered(r); fail() } catch (e: Shelf.Unread) { assertEquals("a Zotero RDF export", e.kind); assertTrue(e.why, e.why.startsWith("line ")) }
        // proceedings far from their papers, in another piece of the file
        val far = "@inproceedings{c, crossref={p}, title={The paper}, author={Lee, Bo}}\n" + bib + "@proceedings{p, title={The made-up meeting}, year=1999}\n"; val x = File(tmp.root, "far.bib"); x.writeText(far); assertEquals("The made-up meeting", LibraryStream.gathered(x).first.works.first().csl["container-title"])
    }

    /** Twenty thousand works with an abstract of 1,500 letters each, out and in again, in a program of its own with the memory a device gives. */
    @Test fun twentyThousandWorksGoOutAndComeBackInTheMemoryThereIs() {
        val src = tmp.newFolder("src")
        run { val s = Shelf(src, { f, w -> f.bufferedWriter().use(w) }) { f, t -> f.writeText(t) }; s.bringIn(big(20_000), now); s.arrange { a -> a.copy(about = s.all().withIndex().associate { (i, x) -> x.id to About(emptyList(), listOf(Tag("t${i % 40}")), if (i % 3 == 0) listOf(Note("n$i", "A note on work $i. ".repeat(12), now)) else emptyList()) }) } }
        // (every kind when asked for by name: two minutes; else our own, at both, and the largest of the others)
        val all = System.getenv("EUREFERENCES_SPEED") != null
        for ((memory, kinds) in listOf("384m" to if (all) Out.entries else listOf(Out.RDF), "256m" to listOf(Out.EVERYTHING))) for (o in kinds) {
            val out = File(tmp.root, "out.${o.ending}"); val java = File(System.getProperty("java.home"), "bin/java").path
            for (step in listOf("out", "in")) { val p = ProcessBuilder(java, "-Xmx$memory", "-XX:+UseSerialGC", "-cp", System.getProperty("java.class.path"), "com.eumeter.eureferences.BigLibrary", step, src.path, out.path, o.name).redirectErrorStream(true).start()
                val said = p.inputStream.bufferedReader().readText(); assertTrue("$memory $o $step took too long", p.waitFor(5, TimeUnit.MINUTES)); println("$memory $o $step: ${out.length() / 1048576} MB, $said".trim()); assertEquals("$memory $o $step: $said", 0, p.exitValue()) }
        }
    }

    companion object {
        private val words = "tide silt marsh estuary sediment grain storm surge core record memory archive salt river delta bank shoal channel".split(' ')
        fun big(count: Int): List<Map<String, Any?>> = (0 until count).map { i ->
            fun w(k: Int) = words[(i * 7 + k * 13) % words.size]
            linkedMapOf("id" to "http://zotero.org/users/1234567/items/" + i.toString(32).uppercase().padStart(8, 'A'), "type" to "article-journal", "title" to "${w(1)} ${w(2)} and the ${w(3)} of made-up ${w(4)} number $i", "author" to (0..(i % 5)).map { mapOf("family" to "Auth${(i + it) % 977}", "given" to "Given ${'A' + it}.") },
                "issued" to mapOf("date-parts" to listOf(listOf(1980 + i % 45, 1 + i % 12, 1 + i % 28))), "container-title" to "Journal of made-up ${w(5)} studies", "volume" to "${i % 90 + 1}", "issue" to "${i % 12 + 1}", "page" to "${i % 400 + 1}-${i % 400 + 14}", "DOI" to "10.5555/made.$i", "URL" to "https://example.org/made/$i", "ISSN" to "1234-5678", "language" to "en", "abstract" to (0 until 235).joinToString(" ") { w(it) } + ".") }
    }
}

/** The other program of [LibraryStreamTest]: a library written out ("out"), or a file of it brought into an empty one, saved, and opened again ("in"). */
object BigLibrary {
    @JvmStatic fun main(a: Array<String>) {
        val t = System.nanoTime(); fun ms() = (System.nanoTime() - t) / 1_000_000
        val out = File(a[2]); val how = Out.valueOf(a[3])
        fun open(d: File) = Shelf(d, { f, w -> f.bufferedWriter().use(w) }) { f, x -> f.writeText(x) }
        if (a[0] == "out") { val s = open(File(a[1])); check(s.size == 20_000); out.bufferedWriter().use { s.export(how, null, it) }; println("${ms()} ms"); return }
        val dir = File(out.parentFile, "in-" + a[3]).also { it.deleteRecursively(); it.mkdirs() }
        fun bring() { val s = open(dir); val b = s.bringIn(LibraryStream.gathered(out).first, "2026-12-25T10:00:00Z"); check(s.size == 20_000) { "${s.size}: ${b.words()}" }
            check(s.all().all { "abstract" in it.csl }); val notes = s.all().sumOf { s.arrangement.of(it.id).notes.size }; check(how == Out.CSL || notes == 6667) { "$notes notes" }; shown(s) }
        bring(); print("brought in, saved and shown ${ms()} ms, ")
        val s = open(dir); check(s.size == 20_000); val l = shown(s); System.gc(); val r = Runtime.getRuntime(); println("opened again ${ms()} ms, ${(r.totalMemory() - r.freeMemory()) / 1048576} MB held with ${l.size} rows"); dir.deleteRecursively()
    }
    /** What a list shows and a search reads, as the program holds it for every work. */
    private fun shown(s: Shelf): List<Placed> = s.all().map { Placed(it.csl, it.work, s.arrangement.of(it.id)).also { p -> p.words } }
}
