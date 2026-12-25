package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Preprints and their published versions (docs/EUREFERENCES.md). Every work, name, DOI and number here is made up: the
 * DOIs only have the shapes the servers give theirs. Nothing is asked of any service.
 */
class PreprintsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = "2026-12-23T10:00:00Z"
    private fun shelf(dir: File = tmp.root) = Shelf(dir) { f, t -> f.writeText(t) }
    private fun people(vararg families: String) = families.map { mapOf("family" to it, "given" to "Ada") }
    private fun date(y: Int, m: Int? = null) = mapOf("date-parts" to listOf(listOfNotNull(y.toDouble(), m?.toDouble())))
    private val six = arrayOf("Okafor", "Lindqvist", "Marchetti", "Tanaka", "Novak", "Brandt")
    private fun pre(id: String = "t://pre", title: String = "Tidal memory in estuarine sediments", y: Int = 2023, m: Int? = 4, authors: Array<String> = six, more: Map<String, Any?> = emptyMap()): Map<String, Any?> =
        mapOf<String, Any?>("id" to id, "type" to "article", "title" to title, "author" to people(*authors), "issued" to date(y, m), "publisher" to "bioRxiv", "DOI" to "10.1101/2023.04.01.535000", "genre" to "Preprint") + more
    private fun pub(id: String = "t://pub", title: String = "Tidal memory in estuarine sediments", y: Int = 2024, m: Int? = 6, authors: Array<String> = six, more: Map<String, Any?> = emptyMap()): Map<String, Any?> =
        mapOf<String, Any?>("id" to id, "type" to "article-journal", "title" to title, "author" to people(*authors), "issued" to date(y, m), "container-title" to "Journal of Coastal Methods", "volume" to "12", "page" to "45-67", "DOI" to "10.5555/jcm.2024.0345") + more
    private fun placed(vararg items: Map<String, Any?>) = items.map { Placed(it, CslJson.sourced(listOf(it)).first().first, About()) }
    private fun pairs(vararg items: Map<String, Any?>) = Preprints.pairs(placed(*items))
    private fun server(csl: Map<String, Any?>) = Preprints.sign(csl)?.server?.name
    private fun doi(d: String, type: String = "article-journal") = mapOf<String, Any?>("type" to type, "title" to "A made-up work", "DOI" to d)

    // ── 1. knowing a preprint ────────────────────────────────────────────

    @Test fun `every server is known by the shape of its DOI`() {
        val shapes = listOf(
            "10.48550/arXiv.2101.00001" to "arXiv", "10.1101/2023.04.01.535000" to "bioRxiv", "10.1101/123456" to "bioRxiv", "10.31234/osf.io/abcd3" to "PsyArXiv", "10.31235/osf.io/abcd3" to "SocArXiv",
            "10.31219/osf.io/abcd3" to "OSF Preprints", "10.2139/ssrn.1234567" to "SSRN", "10.26434/chemrxiv-2023-abcde" to "ChemRxiv", "10.26434/chemrxiv.1234567.v1" to "ChemRxiv", "10.21203/rs.3.rs-123456/v1" to "Research Square",
            "10.20944/preprints202301.0001.v1" to "Preprints.org", "10.36227/techrxiv.1234567.v1" to "TechRxiv", "10.7287/peerj.preprints.1234v1" to "PeerJ Preprints", "10.1002/essoar.10501234.1" to "ESSOAr",
            "10.2196/preprints.12345" to "JMIR Preprints", "10.1590/SciELOPreprints.1234" to "SciELO Preprints", "10.31124/advance.1234567.v1" to "Advance",
            // from memory, said so in the list
            "10.31223/X5ABCD" to "EarthArXiv", "10.35542/osf.io/abcd3" to "EdArXiv", "10.31222/osf.io/abcd3" to "MetaArXiv", "10.31224/1234" to "engrXiv", "10.32942/X2ABCD" to "EcoEvoRxiv", "10.22541/au.123456789.12345678/v1" to "Authorea",
            "10.33774/coe-2023-abcde" to "Cambridge Open Engage", "10.32388/ABCDEF" to "Qeios",
        )
        for ((d, name) in shapes) assertEquals(d, name, server(doi(d)))
        // the prefix alone is not enough where a publisher's journals share it
        for (d in listOf("10.1101/gr.123456.119", "10.1101/cshperspect.a012345", "10.1101/pdb.prot098765", "10.5555/jcs.2019.0345", "10.1038/s41586-021-00001-1")) assertNull(d, Preprints.sign(doi(d)))
        // Zenodo holds data and software too: only a work that says it is a preprint
        assertNull(Preprints.sign(doi("10.5281/zenodo.1234567", "dataset"))); assertEquals("Zenodo", server(doi("10.5281/zenodo.1234567", "article")))
        assertEquals("Zenodo", server(doi("10.5281/zenodo.1234567", "report") + ("genre" to "Preprint")))
        assertTrue(PreprintServers.ALL.filter { !it.sure }.map { it.name }.containsAll(listOf("EarthArXiv", "EdArXiv", "Authorea")))
    }

    @Test fun `versions and arXiv numbers, old and new`() {
        fun sign(vararg f: Pair<String, Any?>) = Preprints.sign(mapOf<String, Any?>("type" to "article", "title" to "A made-up work") + f)!!
        sign("number" to "arXiv:2101.00001v3").let { assertEquals("arXiv", it.server!!.name); assertEquals("2101.00001", it.id); assertEquals("v3", it.version) }
        sign("URL" to "https://arxiv.org/abs/hep-th/9901001v2").let { assertEquals("hep-th/9901001", it.id); assertEquals("v2", it.version) }
        sign("note" to "arXiv: math.AG/0601001").let { assertEquals("math.AG/0601001", it.id); assertEquals("", it.version) }
        sign("DOI" to "10.48550/arXiv.2101.00001").let { assertEquals("2101.00001", it.id) }
        sign("publisher" to "arXiv", "number" to "0704.0001").let { assertEquals("0704.0001", it.id) }
        sign("DOI" to "10.21203/rs.3.rs-123456/v2").let { assertEquals("10.21203/rs.3.rs-123456", it.id); assertEquals("v2", it.version) }
        sign("DOI" to "10.20944/preprints202301.0001.v1").let { assertEquals("v1", it.version) }
        sign("DOI" to "10.1101/2023.04.01.535000", "version" to "2").let { assertEquals("v2", it.version); assertEquals("10.1101/2023.04.01.535000", it.id) }
        sign("publisher" to "HAL", "URL" to "https://hal.science/hal-01234567v2").let { assertEquals("HAL", it.server!!.name); assertEquals("hal-01234567", it.id); assertEquals("v2", it.version) }
        // bioRxiv and medRxiv share their DOIs: the other fields say which
        assertEquals("medRxiv", sign("DOI" to "10.1101/2023.04.01.23288000", "publisher" to "medRxiv").server!!.name)
        assertTrue(sign("DOI" to "10.1101/2023.04.01.23288000").why, "or medRxiv's" in sign("DOI" to "10.1101/2023.04.01.23288000").why)
    }

    @Test fun `a preprint is known however its file names it`() {
        // Zotero's Preprint as CSL-JSON
        assertEquals("PsyArXiv", server(mapOf("type" to "article", "title" to "T", "publisher" to "PsyArXiv", "genre" to "Preprint")))
        assertNotNull("Zotero's own kind, with no server named", Preprints.sign(mapOf("type" to "article", "title" to "T")))
        // BibTeX, each way it is written
        fun bib(text: String) = BibTex.gathered(text).works.single().csl
        assertEquals("arXiv", server(bib("@misc{a, title={T}, author={Okafor, Ada}, year={2021}, eprint={2101.00001}, archivePrefix={arXiv}, primaryClass={cs.CL}}")))
        assertEquals("arXiv", server(bib("@unpublished{a, title={T}, author={Okafor, Ada}, year={2021}, eprint={2101.00001}, archivePrefix={arXiv}}")))
        assertEquals("arXiv", server(bib("@article{a, title={T}, author={Okafor, Ada}, year={2021}, eprint={2101.00001}, archivePrefix={arXiv}}")))
        assertEquals("arXiv", server(bib("@article{a, title={T}, author={Okafor, Ada}, year={2021}, journal={arXiv preprint arXiv:2101.00001}}")))
        assertEquals("bioRxiv", server(bib("@article{a, title={T}, author={Okafor, Ada}, year={2023}, journal={bioRxiv}, doi={10.1101/2023.04.01.535000}}")))
        assertEquals("the published DOI is told from arXiv's own field", "Journal reference: J. Coastal Methods 12, 45 (2024)", bib("@misc{a, title={T}, author={Okafor, Ada}, year={2021}, eprint={2101.00001}, archivePrefix={arXiv}, journal-ref={J. Coastal Methods 12, 45 (2024)}}")["note"])
        // an article that has a journal is the article, whatever number it carries
        assertNull(Preprints.sign(bib("@article{a, title={T}, author={Okafor, Ada}, year={2021}, journal={Journal of Coastal Methods}, eprint={2101.00001}, archivePrefix={arXiv}}")))
        assertNull(Preprints.sign(mapOf("type" to "article-journal", "title" to "T", "container-title" to "Journal of Coastal Methods", "note" to "arXiv: 2101.00001", "URL" to "https://arxiv.org/abs/2101.00001")))
        // RIS
        fun ris(text: String) = Ris.gathered(text).works.single().csl
        assertEquals("SSRN", server(ris("TY  - UNPB\nAU  - Okafor, Ada\nTI  - T\nPY  - 2022\nPB  - SSRN\nDO  - 10.2139/ssrn.1234567\nER  - \n")))
        assertNotNull(Preprints.sign(ris("TY  - PREPRINT\nAU  - Okafor, Ada\nTI  - T\nPY  - 2022\nER  - \n")))
        assertEquals("Research Square", server(ris("TY  - GEN\nAU  - Okafor, Ada\nTI  - T\nPY  - 2022\nUR  - https://www.researchsquare.com/article/rs-123456/v1\nER  - \n")))
        // an entry read from a reference list
        assertEquals("arXiv", Preprints.sign(Work(authors = listOf(Person("Okafor", "A.")), year = 2021, title = "T", container = "arXiv preprint arXiv:2101.00001"))?.server?.name)
        assertEquals("bioRxiv", Preprints.sign(Work(authors = listOf(Person("Okafor", "A.")), year = 2023, title = "T", container = "bioRxiv", doi = "10.1101/2023.04.01.535000"))?.server?.name)
        // and what is none
        assertNull(Preprints.sign(mapOf("type" to "book", "title" to "T", "publisher" to "Harbour Lane Press")))
        assertNull(Preprints.sign(mapOf("type" to "webpage", "title" to "T", "URL" to "https://example.org/a")))
        assertNull(Preprints.sign(Work(authors = listOf(Person("Okafor", "A.")), year = 2019, title = "T", container = "Journal of Coastal Studies")))
    }

    // ── 2. pairing ───────────────────────────────────────────────────────

    @Test fun `what the works themselves state is sure`() {
        fun sure(vararg items: Map<String, Any?>) = pairs(*items).single().also { assertTrue(it.words(), it.sure); assertEquals("t://pre", it.preprint.id); assertEquals("t://pub", it.published.id) }.words()
        val other = pub(title = "Sediment clocks, a second look", authors = arrayOf("Novak"))   // a title that changed: no rule would find it
        assertTrue(sure(pre(more = mapOf("relation" to mapOf("is-preprint-of" to listOf(mapOf("id-type" to "doi", "id" to "10.5555/JCM.2024.0345"))))), other).contains("names the article's DOI"))
        assertTrue(sure(pre(), other + ("relation" to mapOf("has-preprint" to listOf(mapOf("id-type" to "doi", "id" to "https://doi.org/10.1101/2023.04.01.535000"))))).contains("names the preprint's DOI"))
        assertTrue(sure(pre(more = mapOf("note" to "Some words.\nPublished as: https://doi.org/10.5555/jcm.2024.0345")), other).contains("names the article's DOI"))
        assertTrue(sure(pre(), other + ("note" to "Preprint: 10.1101/2023.04.01.535000")).contains("names the preprint's DOI"))
        val arxiv = mapOf<String, Any?>("id" to "t://pre", "type" to "article", "title" to "Tidal memory", "author" to people("Okafor"), "issued" to date(2021), "publisher" to "arXiv", "number" to "arXiv:2101.00001")
        assertTrue(sure(arxiv, other + ("note" to "arXiv: 2101.00001v2")).contains("arXiv number"))
        assertTrue(sure(arxiv, other + ("note" to "Preprint: arXiv:2101.00001")).contains("arXiv number"))
        // arXiv's own record puts the published DOI in the preprint's DOI field
        assertTrue(sure(arxiv + ("DOI" to "10.5555/jcm.2024.0345"), other).contains("same DOI"))
        // a DOI on a line that states nothing is the work's own, and pairs nothing
        assertTrue(pairs(pre(more = mapOf("note" to "DOI: 10.5555/jcm.2024.0345")), other).isEmpty())
    }

    @Test fun `by rule, with the evidence said`() {
        val p = pairs(pre(), pub(authors = arrayOf("Okafor", "Lindqvist", "Marchetti", "Tanaka", "Novak"))).single()
        assertFalse(p.sure); assertEquals("same title, 5 of 6 authors, 14 months apart", p.words())
        assertEquals("same title, the same 6 authors, the same year", pairs(pre(m = null), pub(y = 2023, m = null)).single().words())
        assertEquals("same title, the same 6 authors, 3 years apart", pairs(pre(m = null), pub(y = 2026)).single().words())
        // case, punctuation, accents, LaTeX, "The", a subtitle added or dropped
        for (t in listOf("TIDAL MEMORY IN ESTUARINE SEDIMENTS.", "The tidal memory in estuarine sédiments", "Tidal {M}emory in \\emph{estuarine} sediments", "Tidal memory in estuarine sediments: a ten-year record", "Tidal memory in estuarine sediments? Evidence from cores"))
            assertEquals(t, 1, pairs(pre(), pub(title = t)).size)
        assertEquals("same title, with a subtitle on one", pairs(pre(title = "Tidal memory in estuarine sediments: evidence from cores"), pub()).single().evidence[0])
        // a few words off
        assertEquals("nearly the same title", pairs(pre(title = "Tidal memory in the estuarine sediments of the northern Wadden coast and its outer islands"), pub(title = "Tidal memory in estuarine sediments of the northern Wadden coast and outer islands")).single().evidence[0])
        // an author list cut short is held against what it has
        val cut = placed(pre(authors = arrayOf("Okafor", "Lindqvist")), pub()).let { (a, b) -> listOf(Placed(a.csl, a.work.copy(etAl = true), About()), b) }
        assertEquals("2 of 2 authors listed", Preprints.pairs(cut).single().evidence[1])
        // related in Zotero counts, and is said
        val rel = placed(pre(), pub()).let { (a, b) -> listOf(Placed(a.csl, a.work, About(related = listOf("t://pub"))), b) }
        assertTrue(Preprints.pairs(rel).single().words().endsWith("you have them as related"))
    }

    @Test fun `near misses are not paired`() {
        fun none(why: String, a: Map<String, Any?>, b: Map<String, Any?>) = assertTrue(why + ": " + pairs(a, b).joinToString { it.words() }, pairs(a, b).isEmpty())
        none("a reply", pre(), pub(title = "Reply to: Tidal memory in estuarine sediments"))
        none("a commentary", pre(), pub(title = "Tidal memory in estuarine sediments: a commentary"))
        none("an erratum", pre(), pub(title = "Erratum: Tidal memory in estuarine sediments"))
        none("a correction", pre(), pub(title = "Correction to: Tidal memory in estuarine sediments"))
        none("part 1 and part 2", pre(title = "Tidal memory in estuarine sediments, part 1"), pub(title = "Tidal memory in estuarine sediments, part 2"))
        none("part I and part II", pre(title = "Tidal memory in estuarine sediments I"), pub(title = "Tidal memory in estuarine sediments II"))
        none("a conference abstract", pre(), pub(more = mapOf("type" to "paper-conference", "container-title" to "Coastal Meeting 2024: Abstracts", "page" to "112")))
        none("a poster", pre(), pub(more = mapOf("type" to "speech", "genre" to "Poster")))
        none("another paper of the same group", pre(), pub(title = "Tidal memory in estuarine sediment flows"))
        none("another paper of the same group, longer", pre(title = "Tidal memory in the estuarine sediments of the northern coast"), pub(title = "Tidal memory in the estuarine sediments of the southern coast"))
        none("published before the preprint", pre(), pub(y = 2022))
        none("published the month before", pre(y = 2023, m = 6), pub(y = 2023, m = 5))
        none("too long after", pre(), pub(y = 2023 + Preprints.SPAN_YEARS + 1))
        none("another first author", pre(), pub(authors = arrayOf("Lindqvist", "Okafor", "Marchetti", "Tanaka", "Novak", "Brandt")))
        none("hardly an author in common", pre(), pub(authors = arrayOf("Okafor", "Adeyemi", "Berg", "Castell", "Dvorak", "Eze")))
        none("no year to go by", pre(), pub() - "issued")
        none("two preprints", pre(), pre(id = "t://pub", more = mapOf("DOI" to "10.1101/2023.05.01.540000")))
        none("a book of the same name", pre(), pub(more = mapOf("type" to "motion_picture")))
        // two articles fit one preprint equally: neither is proposed, the person links by hand
        assertTrue(pairs(pre(), pub(), pub(id = "t://pub2", more = mapOf("DOI" to "10.5555/other.1"))).isEmpty())
        // a title that changed is missed by rule: known, and said in the notes
        none("a changed title", pre(), pub(title = "How estuaries remember their tides"))
    }

    // ── 3. one work, nothing lost ────────────────────────────────────────

    @Test fun `a pair becomes one work, both stay whole in the file, and undo splits them exactly`() {
        val s = shelf(); s.bringIn(listOf(pre(), pub(), pub(id = "t://other", title = "Salt", authors = arrayOf("Berg"), more = mapOf("DOI" to "10.5555/other.9"))), now)
        val (f, _) = s.newFolder("Thesis"); val (g, _) = s.newFolder("Methods")
        s.arrange { it.with("t://pre", About(folders = listOf(f.id), tags = listOf(Tag("to read"), Tag("cores")), notes = listOf(Note("n-1", "Read the methods again.")), files = listOf(Linked("/made/up/preprint.pdf"))))
            .with("t://pub", About(folders = listOf(g.id), tags = listOf(Tag("cores")), files = listOf(Linked("/made/up/article.pdf")))) }
        val works = File(tmp.root, "library.json").readText(); val arranged = File(tmp.root, "arrangement.json").readText()
        val p = s.versionPairs().single(); assertFalse(p.sure)
        // a preprint and its article are two versions, never "the same work twice": merging them is not offered, with or without a DOI
        assertTrue(Doubles.of(s.placed()).isEmpty()); assertTrue(Doubles.of(listOf(pre(more = mapOf("DOI" to "")), pub(more = mapOf("DOI" to ""))).map { Placed(it, CslJson.sourced(listOf(it)).first().first, About()) }).isEmpty())
        assertEquals("two copies of the preprint still are", 1, Doubles.of(listOf(pre(), pre(id = "t://pre2")).map { Placed(it, CslJson.sourced(listOf(it)).first().first, About()) }).size)
        assertTrue("a guess is never taken by itself", s.linkStated(now).second.nothing)
        val c = s.linkVersions(p.preprint.id, p.published.id, "rule", now)
        // the works' file is untouched: two ordinary items any program reads
        assertEquals(works, File(tmp.root, "library.json").readText()); assertEquals(3, CslJson.parse(works).size)
        val v = s.publishedOf("t://pre")!!; assertEquals("t://pub", v.published.id); assertEquals("rule", v.version.how); assertEquals(listOf("t://pre"), s.preprintsOf("t://pub").map { it.preprint.id })
        // folders and tags are the union on the published work; notes and files stay with the version they belong to
        assertEquals(listOf(g.id, f.id), s.arrangement.of("t://pub").folders); assertEquals(listOf("cores", "to read"), s.arrangement.of("t://pub").tags.map { it.name })
        assertEquals(listOf("/made/up/preprint.pdf"), s.arrangement.of("t://pre").files.map { it.path }); assertEquals(1, s.arrangement.of("t://pre").notes.size); assertEquals(listOf("/made/up/article.pdf"), s.arrangement.of("t://pub").files.map { it.path })
        assertTrue(s.versionPairs().isEmpty())
        // read again from the files
        val again = shelf(); assertEquals("t://pub", again.publishedOf("t://pre")!!.published.id); assertTrue("\"versions\"" in File(tmp.root, "arrangement.json").readText())
        // undo: exactly as it was, byte for byte
        s.undo(c); assertNull(s.publishedOf("t://pre")); assertEquals(arranged, File(tmp.root, "arrangement.json").readText()); assertEquals(works, File(tmp.root, "library.json").readText())
        assertEquals(1, s.versionPairs().size)
    }

    @Test fun `split, not the same, cite the preprint, and a link by hand`() {
        val s = shelf(); s.bringIn(listOf(pre(), pub(), pub(id = "t://changed", title = "How estuaries remember their tides", more = mapOf("DOI" to "10.5555/jcm.2024.0999"))), now)
        s.arrange { it.with("t://pre", About(tags = listOf(Tag("to read")))) }
        s.linkVersions("t://pre", "t://pub", "rule", now); s.arrange { it.with("t://pub", it.of("t://pub").copy(tags = it.of("t://pub").tags + Tag("mine"))) }
        assertNotNull(s.library().published(s.item("t://pre")!!.work)); assertTrue(s.library().published(s.item("t://pre")!!.work)!!.why, s.library().published(s.item("t://pre")!!.work)!!.why == "cited as a bioRxiv preprint (2023); published in Journal of Coastal Methods (2024)")
        // this one work is cited as its preprint on purpose
        s.citePreprint("t://pre", true); assertNull(s.library().published(s.item("t://pre")!!.work)); assertTrue(shelf().publishedOf("t://pre")!!.version.citePreprint)
        s.citePreprint("t://pre", false); assertNotNull(s.library().published(s.item("t://pre")!!.work))
        // or every work, by the general choice
        s.preferPublished = false; assertNull(s.library().published(s.item("t://pre")!!.work)); s.preferPublished = true
        // split: the tag the article got from the preprint goes, the one put there since stays, and the pair is not proposed again
        s.split("t://pre"); assertNull(s.publishedOf("t://pre")); assertEquals(listOf("mine"), s.arrangement.of("t://pub").tags.map { it.name }); assertEquals(listOf("to read"), s.arrangement.of("t://pre").tags.map { it.name })
        assertTrue(s.versionPairs().isEmpty()); assertTrue(shelf().versionPairs().isEmpty())
        // by hand: a title that changed, which no rule finds
        assertFalse(s.linkVersions("t://pre", "t://changed", "hand", now).nothing); assertEquals("t://changed", s.publishedOf("t://pre")!!.published.id)
        assertTrue(s.linkVersions("t://changed", "t://pre", "hand", now).nothing); assertTrue(s.linkVersions("t://pre", "t://pre", "hand", now).nothing); assertTrue(s.linkVersions("t://pre", "nobody", "hand", now).nothing)
        // "not the same" on a proposal
        val t = shelf(File(tmp.root, "t")); t.bringIn(listOf(pre(), pub()), now); assertEquals(1, t.versionPairs().size); t.notVersions("t://pre", "t://pub"); assertTrue(t.versionPairs().isEmpty())
        t.linkVersions("t://pre", "t://pub", "hand", now); assertEquals("t://pub", t.publishedOf("t://pre")!!.published.id); assertTrue(t.arrangement.apart.isEmpty())
    }

    @Test fun `stated pairs are made one at once, shown and undoable, and a deleted or merged work keeps the rest right`() {
        val s = shelf()
        s.bringIn(listOf(pre(more = mapOf("note" to "Published as: 10.5555/jcm.2024.0345")), pub(), pre(id = "t://pre2", title = "Salt in rivers", more = mapOf("DOI" to "10.1101/2023.06.01.540000")), pub(id = "t://pub2", title = "Salt in rivers", more = mapOf("DOI" to "10.5555/jcm.2024.0777"))), now)
        val (made, c) = s.linkStated(now); assertEquals(listOf("t://pre"), made.map { it.preprint.id }); assertEquals("data", s.publishedOf("t://pre")!!.version.how)
        assertEquals(listOf("t://pre2"), s.versionPairs().map { it.preprint.id })
        s.undo(c); assertNull(s.publishedOf("t://pre")); s.linkStated(now)
        // the article in the bin: the preprint stands alone, and is one with it again when it is put back
        val gone = s.remove(listOf("t://pub"), now); assertNull(s.publishedOf("t://pre")); assertTrue(s.versions().isEmpty()); s.undo(gone); assertEquals("t://pub", s.publishedOf("t://pre")!!.published.id)
        // a double of the article merged into it: the preprint follows
        s.bringIn(listOf(pub(id = "t://twin", more = mapOf("DOI" to "10.5555/jcm.2024.0345x"))), now); s.linkVersions("t://pre2", "t://pub2", "rule", now)
        s.merge("t://twin", listOf("t://pub"), now); assertEquals("t://twin", s.publishedOf("t://pre")!!.published.id); assertEquals("t://pub2", s.publishedOf("t://pre2")!!.published.id)
    }

    @Test fun `it travels in our own file, a plain file stays plain, and an older library opens`() {
        val s = shelf(); s.bringIn(listOf(pre(), pub()), now); s.linkVersions("t://pre", "t://pub", "rule", now); s.citePreprint("t://pre", true)
        // the phone gets it with the library file
        val t = shelf(File(tmp.root, "phone")); t.bringIn(Shelf.gathered("library.json", s.export(Out.EVERYTHING)), now)
        assertEquals("t://pub", t.publishedOf("t://pre")!!.published.id); assertTrue(t.publishedOf("t://pre")!!.version.citePreprint)
        // and the add-ons, which read the same file without a shelf
        val lib = ListLibrary.of("library.json", s.export(Out.EVERYTHING)); assertNull("cited as the preprint on purpose", lib.published(lib.works().first { it.doi.startsWith("10.1101") }))
        s.citePreprint("t://pre", false); val lib2 = ListLibrary.of("library.json", s.export(Out.EVERYTHING)); assertEquals("Journal of Coastal Methods", lib2.published(lib2.works().first { it.doi.startsWith("10.1101") })!!.work.container)
        // what was said to be two works there stays two here
        s.split("t://pre"); val u = shelf(File(tmp.root, "u")); u.bringIn(Shelf.gathered("library.json", s.export(Out.EVERYTHING)), now); assertTrue(u.versionPairs().isEmpty())
        // plain CSL JSON for other programs: two whole works and nothing of ours
        val plain = s.export(Out.CSL); assertEquals(2, CslJson.parse(plain).size); assertFalse("eureferences" in plain)
        // a plain file of another program's: only what its works state is taken, a guess never
        val theirs = ListLibrary.ofCsl(listOf(pre(), pub())); assertNull(theirs.published(theirs.works()[0]))
        val stated = ListLibrary.ofCsl(listOf(pre(more = mapOf("note" to "Published as: 10.5555/jcm.2024.0345")), pub())); assertEquals(stated.works()[1], stated.published(stated.works()[0])!!.work)
        // a library from before this was built
        val old = File(tmp.root, "old").apply { mkdirs() }; File(old, "library.json").writeText(Json.write(listOf(pre(), pub()))); File(old, "arrangement.json").writeText("""{"format":1,"folders":[],"works":{"t://pre":{"tags":["x"]}}}""")
        val o = shelf(old); assertTrue(o.versions().isEmpty()); assertEquals(1, o.versionPairs().size); assertEquals(listOf("x"), o.arrangement.of("t://pre").tags.map { it.name })
    }

    @Test fun `one device makes them one and the other has it, and a split is carried too`() {
        var time = 1_800_000_000_000L
        class Dev(val name: String) {
            val home = File(tmp.root, name); val carry = File(home, "carry"); val s = shelf(home.apply { mkdirs() })
            val sync = LibrarySync(s, home, carry, { f, t -> f.parentFile.mkdirs(); f.writeText(t) }, name, { now }, { time }, "")
            fun did(act: (Shelf) -> Unit) { time += 1000; act(s); sync.note() }
            fun own() = File(carry, "log").listFiles { f -> f.name.startsWith(sync.me + ".") }.orEmpty()
        }
        val c = Dev("Computer"); val p = Dev("Phone")
        fun settle() = repeat(4) { for ((a, b) in listOf(c to p, p to c)) { val to = File(b.carry, "log").apply { mkdirs() }; for (f in a.own()) f.copyTo(File(to, f.name), overwrite = true) }; time += 1000; c.sync.step(); time += 1000; p.sync.step() }
        c.s.bringIn(listOf(pre(), pub()), now); c.sync.step(); settle(); assertEquals(2, p.s.size)
        c.did { it.arrange { a -> a.with("t://pre", About(tags = listOf(Tag("to read")))) } }; c.did { it.linkVersions("t://pre", "t://pub", "rule", now) }; settle()
        assertEquals("t://pub", p.s.publishedOf("t://pre")!!.published.id); assertEquals("rule", p.s.publishedOf("t://pre")!!.version.how); assertEquals(listOf("to read"), p.s.arrangement.of("t://pub").tags.map { it.name })
        assertNotNull(p.s.library().published(p.s.item("t://pre")!!.work))
        p.did { it.citePreprint("t://pre", true) }; settle(); assertTrue(c.s.publishedOf("t://pre")!!.version.citePreprint)
        p.did { it.split("t://pre") }; settle(); assertNull(c.s.publishedOf("t://pre")); assertTrue(c.s.versionPairs().isEmpty()); assertEquals(c.s.arrangement.apart, p.s.arrangement.apart)
        assertTrue(c.s.arrangement.of("t://pub").tags.isEmpty())
    }

    // ── 4. citing ────────────────────────────────────────────────────────

    private val preEntry = "Okafor, A., Lindqvist, A., Marchetti, A., Tanaka, A., Novak, A., & Brandt, A. (2023). Tidal memory in estuarine sediments. bioRxiv. https://doi.org/10.1101/2023.04.01.535000"
    private val pubEntry = "Okafor, A., Lindqvist, A., Marchetti, A., Tanaka, A., Novak, A., & Brandt, A. (2024). Tidal memory in estuarine sediments. Journal of Coastal Methods, 12, 45–67. https://doi.org/10.5555/jcm.2024.0345"
    private fun linked(cite: Boolean = false): Shelf = shelf(tmp.newFolder()).also { it.bringIn(listOf(pre(), pub(), pub(id = "t://salt", title = "Salt", y = 2020, authors = arrayOf("Berg"), more = mapOf("DOI" to "10.5555/jcm.2020.0001"))), now); it.linkVersions("t://pre", "t://pub", "rule", now); if (cite) it.citePreprint("t://pre", true) }

    @Test fun `a typed citation of the preprint is proposed as the published version, with its page, and never the other way`() {
        val text = "Sediment remembers (see Okafor et al., 2023, p. 14), and salt too (Berg, 2020).\n\nReferences\n\nBerg, A. (2020). Salt. Journal of Coastal Methods, 12, 45–67. https://doi.org/10.5555/jcm.2020.0001\n$preEntry\n"
        val lib = linked().library(); val edits = Corrections.propose(text, lib, Style.APA7)
        val cite = edits.single { it.oldText.startsWith("(see Okafor") }
        assertEquals("(see Okafor et al., 2024, p. 14)", cite.newText); assertEquals("cited as a bioRxiv preprint (2023); published in Journal of Coastal Methods (2024)", cite.reason)
        val entry = edits.single { it.oldText == preEntry }; assertEquals(pubEntry, entry.newText); assertEquals(cite.reason, entry.reason)
        assertEquals(2, edits.size)
        // nothing is applied by itself; taken, the document is right and nothing more is proposed
        val out = Corrections.apply(text, edits); assertTrue(out, "(see Okafor et al., 2024, p. 14)" in out && pubEntry in out && "bioRxiv" !in out); assertTrue(Corrections.propose(out, lib, Style.APA7).isEmpty())
        // a document that cites the published version is left alone
        assertTrue(Corrections.propose(out.replace("2024, p. 14", "2024"), lib, Style.APA7).none { "preprint" in it.reason })
        // the person cites this preprint on purpose, or preprints in general: nothing is proposed
        assertTrue(Corrections.propose(text, linked(cite = true).library(), Style.APA7).isEmpty())
        assertTrue(Corrections.propose(text, linked().also { it.preferPublished = false }.library(), Style.APA7).isEmpty())
        // not linked: a guess proposes nothing in a document
        val loose = shelf(tmp.newFolder()).also { it.bringIn(listOf(pre(), pub(), pub(id = "t://salt", title = "Salt", y = 2020, authors = arrayOf("Berg"), more = mapOf("DOI" to "10.5555/jcm.2020.0001"))), now) }
        assertTrue(Corrections.propose(text, loose.library(), Style.APA7).isEmpty())
        // in a CSL style too
        val apa = Styles(StyleFolder(null)).hand("apa"); val csl = Corrections.propose(text, lib, apa)
        assertTrue(csl.joinToString("\n") { it.newText }, csl.any { it.newText == "(see Okafor et al., 2024, p. 14)" && "published in Journal of Coastal Methods" in it.reason })
        // making typed citations live is not the place to change what is cited: the preprint stays the preprint
        assertTrue(Meant(text, lib).found.values.any { it.work.doi.startsWith("10.1101") })
    }

    @Test fun `a document that cites both is told so, and the preprint's entry can go`() {
        val text = "First (Okafor et al., 2023) and later (Okafor et al., 2024).\n\nReferences\n\n$preEntry\n$pubEntry\n"
        val lib = linked().library(); val report = Matcher.check(text, lib)
        val both = report.issues(IssueKind.PREPRINT_AND_PUBLISHED).single(); assertTrue(both.message, "is the preprint of" in both.message && "the same work twice" in both.message)
        assertTrue(report.toText(), "A preprint and its published version, both in the list (1)" in report.toText())
        val edits = Corrections.propose(text, lib, Style.APA7)
        assertEquals("(Okafor et al., 2024)", edits.single { it.oldText == "(Okafor et al., 2023)" }.newText)
        val gone = edits.single { it.newText.isEmpty() }; assertEquals("$preEntry\n", gone.oldText); assertTrue(gone.reason, gone.reason.startsWith("the same work twice in the list"))
        val out = Corrections.apply(text, edits); assertEquals("First (Okafor et al., 2024) and later (Okafor et al., 2024).\n\nReferences\n\n$pubEntry\n", out)
        // without a library: the list alone shows it, by rule, and says it is a guess
        val alone = Matcher.check(text).issues(IssueKind.PREPRINT_AND_PUBLISHED).single(); assertTrue(alone.message, "it looks so: same title" in alone.message && "the same 6 authors" in alone.message)
        // a numbered list keeps its entries: its numbers are cited
        val numbered = "First [1] and later [2].\n\nReferences\n\n[1] A. Okafor et al., \"Tidal memory in estuarine sediments,\" bioRxiv, 2023, doi: 10.1101/2023.04.01.535000.\n[2] A. Okafor et al., \"Tidal memory in estuarine sediments,\" Journal of Coastal Methods, vol. 12, pp. 45–67, 2024, doi: 10.5555/jcm.2024.0345.\n"
        assertEquals(1, Matcher.check(numbered, lib).issues(IssueKind.PREPRINT_AND_PUBLISHED).size); assertTrue(Corrections.propose(numbered, lib, Style.IEEE).none { it.newText.isEmpty() })
    }

    // ── 5. Word's live fields ────────────────────────────────────────────

    private val ns = """xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main""""
    private val head = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>"""
    private fun zip(vararg parts: Pair<String, String>): ByteArray { val out = ByteArrayOutputStream(); ZipOutputStream(out).use { z -> for ((n, d) in parts) { z.putNextEntry(ZipEntry(n)); z.write(d.toByteArray()); z.closeEntry() } }; return out.toByteArray() }
    private fun unzip(b: ByteArray): Map<String, String> { val out = LinkedHashMap<String, String>(); ZipInputStream(ByteArrayInputStream(b)).use { z -> while (true) { val e = z.nextEntry ?: break; out[e.name] = z.readBytes().toString(Charsets.UTF_8) } }; return out }
    private fun doc(body: String) = WordFile.read(zip("[Content_Types].xml" to """$head<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="xml" ContentType="application/xml"/></Types>""",
        "_rels/.rels" to """$head<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""",
        "word/document.xml" to "$head<w:document $ns><w:body>$body<w:sectPr/></w:body></w:document>"))
    private fun r(s: String) = "<w:r><w:t xml:space=\"preserve\">${Xml.escaped(s)}</w:t></w:r>"
    private fun p(vararg runs: String) = "<w:p>${runs.joinToString("")}</w:p>"
    private fun f(code: String, shown: String) = "<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText xml:space=\"preserve\">${Xml.escaped(code)}</w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r>${r(shown)}<w:r><w:fldChar w:fldCharType=\"end\"/></w:r>"
    private fun code(shown: String, vararg items: String) = """ ADDIN ZOTERO_ITEM CSL_CITATION {"citationID":"a1b2","properties":{"formattedCitation":"x","plainCitation":"$shown","noteIndex":0},"citationItems":[${items.joinToString(",")}],"schema":"${LiveField.SCHEMA}","theirs":7} """
    private fun zid(k: String) = "http://zotero.org/users/1234567/items/$k"
    private fun item(csl: Map<String, Any?>, more: String = "") = """{"id":12,"uris":["${csl["id"]}"],"itemData":${Json.line(csl + ("id" to 12.0))}$more}"""

    @Test fun `a Zotero field of the preprint points at the published item, keeps its page and words, and Zotero still knows it`() {
        val zpre = pre(id = zid("PREP2345")); val zpub = pub(id = zid("PUBL2345")); val salt = pub(id = zid("SALT2345"), title = "Salt", y = 2020, authors = arrayOf("Berg"), more = mapOf("DOI" to "10.5555/jcm.2020.0001"))
        val s = shelf(); s.bringIn(listOf(zpre, zpub, salt), now); s.linkVersions(zid("PREP2345"), zid("PUBL2345"), "rule", now)
        val d = doc(p(r("Sediment "), f(code("(see Okafor et al., 2023, p. 14; Berg, 2020)", item(zpre, ""","locator":"14","label":"page","prefix":"see """"), item(salt)), "(see Okafor et al., 2023, p. 14; Berg, 2020)"), r(".")) + p(f(LiveField.bibliographyCode(), "old list")))
        val c = d.published(s.library(), Style.APA7)
        assertTrue(c.done.joinToString(), c.done[0].startsWith("1 citation of 1 preprint now cites the published version: Okafor et al. 2024")); assertTrue(c.done[0], "cited as a bioRxiv preprint (2023); published in Journal of Coastal Methods (2024)" in c.done[0])
        assertTrue(c.left.joinToString(), c.left.none { "Not in Zotero" in it })
        val out = WordFile.read(c.file.bytes()); val live = out.citations.single().live!!
        assertEquals("(see Okafor et al., 2024, p. 14; Berg, 2020)", out.citations.single().shown)
        val first = live.items[0]; assertEquals(listOf(zid("PUBL2345")), first.uris); assertEquals("Journal of Coastal Methods", first.work!!.container); assertEquals("14", first.json["locator"]); assertEquals("page", first.json["label"]); assertEquals("see ", first.json["prefix"])
        assertEquals(listOf(zid("SALT2345")), live.items[1].uris)
        // what the field carried that is not ours is still there, and the list is written from the published work
        assertTrue(unzip(c.file.bytes()).getValue("word/document.xml").let { "&quot;theirs&quot;:7" in it || "\"theirs\":7" in it }); assertTrue(out.text, "Journal of Coastal Methods" in out.text && "bioRxiv" !in out.text)
        // once done there is nothing to do, and the file given was never changed
        assertTrue(out.published(s.library(), Style.APA7).done.isEmpty()); assertEquals("(see Okafor et al., 2023, p. 14; Berg, 2020)", d.citations.single().shown)
        // changed by hand: left, and said
        val hand = doc(p(f(code("(Okafor et al., 2023)", item(zpre)), "(Okafor and others, 2023)")))
        hand.published(s.library(), Style.APA7).let { assertTrue(it.done.isEmpty()); assertTrue(it.left.single(), "changed by hand" in it.left.single()) }
        // cited as the preprint on purpose: left alone
        s.citePreprint(zid("PREP2345"), true); assertTrue(d.published(s.library(), Style.APA7).done.isEmpty())
    }

    @Test fun `a published version that is not in Zotero is said, and the field carries the work itself`() {
        val zpre = pre(id = zid("PREP2345")); val s = shelf(); s.bringIn(listOf(zpre, pub()), now); s.linkVersions(zid("PREP2345"), "t://pub", "hand", now)
        val d = doc(p(f(code("(Okafor et al., 2023)", item(zpre)), "(Okafor et al., 2023)")))
        val c = d.published(s.library(), Style.APA7)
        assertTrue(c.left.joinToString(), c.left.any { it.startsWith("Not in Zotero: Okafor et al. 2024") && "add it in Zotero" in it })
        val i = WordFile.read(c.file.bytes()).citations.single().live!!.items.single()
        assertEquals(listOf("https://doi.org/10.5555/jcm.2024.0345"), i.uris); assertEquals("Tidal memory in estuarine sediments", i.work!!.title); assertEquals("(Okafor et al., 2024)", WordFile.read(c.file.bytes()).citations.single().shown)
        // the preprint cited beside its own article in one bracket: once is enough
        s.bringIn(listOf(pub(id = zid("PUBL2345"), more = mapOf("DOI" to "10.5555/jcm.2024.0345"))), now)
        val t = shelf(tmp.newFolder()); t.bringIn(listOf(zpre, pub(id = zid("PUBL2345"))), now); t.linkVersions(zid("PREP2345"), zid("PUBL2345"), "rule", now)
        val both = doc(p(f(code("(Okafor et al., 2023, 2024)", item(zpre), item(pub(id = zid("PUBL2345")))), "(Okafor et al., 2023, 2024)")))
        assertEquals("(Okafor et al., 2024)", WordFile.read(both.published(t.library(), Style.APA7).file.bytes()).citations.single().shown)
    }

    // ── 6. an editor, and the add-ons ────────────────────────────────────

    @Suppress("UNCHECKED_CAST")
    @Test fun `an editor is told of live citations of a preprint, and changes them only when asked`() {
        val zpre = pre(id = zid("PREP2345")); val zpub = pub(id = zid("PUBL2345")); val s = shelf(); s.bringIn(listOf(zpre, zpub), now); s.linkVersions(zid("PREP2345"), zid("PUBL2345"), "rule", now)
        val rules = EditorRules { _ -> s.library() to emptyList() }
        val codes = listOf(code("(Okafor et al., 2023, p. 14)", item(zpre, ""","locator":"14","label":"page"""")).trim().removePrefix("ADDIN "))
        val check = rules.answer(mapOf("op" to "check", "text" to "Sediment remembers (Okafor et al., 2023, p. 14).\n", "codes" to codes, "style" to "APA7"))
        assertEquals(true, check["ok"]); assertEquals(1, check["preprints"])
        val found = (check["findings"] as List<Map<String, Any?>>).single { it["kind"] == "PREPRINT_CITED_LIVE" }
        assertTrue(found["message"].toString(), "published in Journal of Coastal Methods (2024). 1 live citation cites the preprint" in found["message"].toString()); assertNotNull(found["at"])
        assertTrue("a live citation is never rewritten as typed text", (check["corrections"] as List<*>).isEmpty())
        val done = rules.answer(mapOf("op" to "publish", "codes" to codes, "style" to "APA7"))
        assertEquals(true, done["ok"]); val field = (done["fields"] as List<Map<String, Any?>>).single()
        assertEquals("(Okafor et al., 2024, p. 14)", field["shown"]); assertEquals(false, field["same"]); assertTrue(field["code"].toString(), "PUBL2345" in field["code"].toString() && "\"locator\":\"14\"" in field["code"].toString() && "PREP2345" !in field["code"].toString())
        assertTrue(done["said"].toString(), done["said"].toString().startsWith("1 citation of 1 preprint now cites the published version."))
        // asked again of the changed document: nothing to do
        assertEquals(false, rules.answer(mapOf("op" to "publish", "codes" to listOf(field["code"]), "style" to "APA7"))["ok"])
    }

    // ── 7. the styles ────────────────────────────────────────────────────

    @Test fun `a preprint is written as one in the styles that have a form for it`() {
        val item = pre(more = mapOf("URL" to "https://www.biorxiv.org/content/10.1101/2023.04.01.535000v1")); val w = CslJson.sourced(listOf(item)).first().first
        fun entry(id: String) = Styles(StyleFolder(null)).hand(id).show(w, item).entry!!.text
        // APA 7, section 10.8: Author (year). Title [Preprint]. Repository. DOI
        assertEquals("Okafor, A., Lindqvist, A., Marchetti, A., Tanaka, A., Novak, A., & Brandt, A. (2023). Tidal memory in estuarine sediments. bioRxiv. https://doi.org/10.1101/2023.04.01.535000", entry("apa").replace(" [Preprint]", "").replace(Regex("\\s+"), " ").trim())
        // Nature's own style names no server: "Preprint at" and the address, as its file says
        assertTrue(entry("nature"), "Preprint at https://doi.org/10.1101/2023.04.01.535000 (2023)" in entry("nature"))
        for (id in listOf("apa", "chicago-author-date", "ieee", "american-medical-association", "modern-language-association")) assertTrue("$id: " + entry(id), "bioRxiv" in entry(id) && "tidal memory in estuarine sediments" in entry(id).lowercase())
        // the six written by hand: the repository stands where the journal would
        assertTrue(Formatter.entry(w, Style.APA7), Formatter.entry(w, Style.APA7).contains("Tidal memory in estuarine sediments. bioRxiv. https://doi.org/10.1101/2023.04.01.535000"))
    }
}
