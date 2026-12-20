package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files

/** eureferences as euoffice's page asks it (docs/EUREFERENCES.md "In euoffice"). Invented works in a throwaway folder; no Zotero. */
class EditorTest {
    private val left = ArrayList<java.io.File>()
    @org.junit.After fun tidy() { left.forEach { it.deleteRecursively() } }
    private fun shelf(): File {
        val dir = Files.createTempDirectory("euref-editor").toFile(); left += dir
        File(dir, "library.json").writeText(CslJson.write(BibTex.parse(Samples.BIB)))
        dir.deleteOnExit()
        return dir
    }
    private fun ask(desk: EditorDesk, vararg pairs: Pair<String, Any?>) = desk.answer(mapOf(*pairs))
    @Suppress("UNCHECKED_CAST") private fun list(m: Map<String, Any?>, k: String) = m[k] as List<Map<String, Any?>>

    // what the engine's Markdown writer gives for such a document: escapes, a heading, an emphasis, a link
    private val md = """# Estuaries remember

Sediment keeps a record of the tides (Okafor et al., 2019)\. *Tanaka* (2017, p\. 14) calls this a slow archive, and see [the report](https://example.org) (Novak, 2016)\.

## References

Okafor, J\. A\., Lindqvist, B\., & Marchetti, C\. (2019)\. Tidal memory in estuarine sediments\. *Journal of Coastal Studies*, 12(3), 45–67\.

Tanaka, H\. (2018)\. The slow archive: Notes on keeping (2nd ed\.)\. Harbour Lane Press\.
""".replace("\\.", ".")

    @Test fun markdownBecomesTheTextAsTyped() {
        val p = Markdown.plain("# Head\n\nA \\*star\\* and *it* with [a link](http://x) \\[1\\]\n\n1. Smith, J. (2019).\n- bullet")
        assertEquals("Head\nA *star* and it with a link [1]\n1. Smith, J. (2019).\nbullet", p.text)
        assertEquals(1, p.phantom.size)
        assertEquals("1. ", p.text.substring(p.phantom[0].first, p.phantom[0].last + 1))
    }

    @Test fun theCheckFindsAndPlacesWhatIsWrong() {
        val desk = EditorDesk(shelf())
        val a = ask(desk, "op" to "check", "md" to md)
        assertEquals(true, a["ok"])
        assertEquals("APA7", a["style"]); assertEquals(true, a["guessed"])
        val kinds = list(a, "findings").map { it["kind"] }
        assertTrue(kinds.toString(), "YEAR_MISMATCH" in kinds && "CITED_NOT_LISTED" in kinds)
        val novak = list(a, "findings").single { it["kind"] == "CITED_NOT_LISTED" }
        @Suppress("UNCHECKED_CAST") val at = novak["at"] as Map<String, String>
        assertEquals("Novak, 2016", at["text"])
        // the place is found once in the text, with its own paragraph around it
        val plain = Markdown.plain(md).text
        assertEquals(1, Regex(Regex.escape(at["pre"] + at["text"] + at["post"])).findAll(plain).count())
        // a loose one the library knows comes with the work meant
        val loose = list(ask(desk, "op" to "check", "md" to "As shown (Okafor, 2019).\n\nReferences\n\nTanaka, H. (2018). The slow archive. Harbour Lane Press."), "findings").single { it["kind"] == "CITED_NOT_LISTED" }
        @Suppress("UNCHECKED_CAST") assertTrue(loose.toString(), ((loose["work"] as Map<String, Any?>)["line"] as String).startsWith("Okafor, J. A."))
        val fixes = list(a, "corrections")
        assertTrue(fixes.toString(), fixes.any { it["old"] == "Tanaka (2017, p. 14)" || (it["old"] as String).contains("2017") })
        fixes.filter { it["whole"] == true }.forEach { f ->
            @Suppress("UNCHECKED_CAST") val w = f["at"] as Map<String, String>
            assertEquals(f["old"], w["text"])
            assertEquals(f.toString(), 1, Regex(Regex.escape(w["pre"] + w["text"] + w["post"])).findAll(plain).count())
        }
    }

    @Test fun anInsertionTakesItsNeighbourAlong() {
        val desk = EditorDesk(shelf())
        val a = ask(desk, "op" to "check", "md" to "Rain (Okafor et al., 2019) and sun (Tanaka, 2018).\n\nReferences\n\nOkafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67. https://doi.org/10.5555/jcs.2019.0345", "style" to "APA7")
        val add = list(a, "corrections").first { (it["reason"] as String).startsWith("entry added") }
        assertTrue(add.toString(), (add["new"] as String).contains("Tanaka") && (add["new"] as String).endsWith(add["old"] as String) || (add["new"] as String).startsWith(add["old"] as String))
        @Suppress("UNCHECKED_CAST") val runs = add["runs"] as List<Map<String, Any?>>
        assertTrue(runs.toString(), runs.any { it["i"] == true && (it["t"] as String).startsWith("The slow archive") })
        assertFalse(list(a, "corrections").any { (it["reason"] as String).contains("—") })
    }

    @Test fun aCitationIsWrittenAsZoterosOwnAndRestyled() {
        val desk = EditorDesk(shelf())
        val found = list(ask(desk, "op" to "search", "q" to "slow archive"), "works")
        assertEquals(1, found.size)
        val id = found[0]["id"] as String
        val c = ask(desk, "op" to "cite", "ids" to listOf(id), "style" to "APA7", "place" to "p. 14")
        assertEquals("(Tanaka, 2018, p. 14)", c["shown"])
        val code = c["code"] as String
        assertTrue(code, code.startsWith("ADDIN ZOTERO_ITEM CSL_CITATION {"))
        assertNotNull(LiveField.citation(code))
        val other = ask(desk, "op" to "cite", "ids" to listOf(list(ask(desk, "op" to "search", "q" to "okafor"), "works")[0]["id"]), "style" to "APA7")["code"] as String
        val r = ask(desk, "op" to "restyle", "codes" to listOf(code, other, "ADDIN EN.CITE <x/>"), "style" to "IEEE")
        val fields = list(r, "fields")
        assertEquals(listOf("[1, p. 14]", "[2]"), fields.take(2).map { it["shown"] })
        assertEquals("ADDIN EN.CITE <x/>", fields[2]["code"])          // another program's field stays as it was
        assertEquals(1, (r["left"] as List<*>).size)
        @Suppress("UNCHECKED_CAST") val l = r["list"] as Map<String, Any?>
        assertEquals(2, l["count"])
        assertTrue((l["plain"] as String).startsWith("[1] H. Tanaka"))
        // a reference mark (OpenDocument) keeps its name's shape and its RND tail
        val mark = ask(desk, "op" to "restyle", "codes" to listOf("ZOTERO_ITEM CSL_CITATION " + code.substringAfter("CSL_CITATION ") + " RNDabc123"), "style" to "MLA9".let { "MLA" }, "form" to "mark")
        val kept = list(mark, "fields")[0]["code"] as String
        assertTrue(kept, kept.startsWith("ZOTERO_ITEM CSL_CITATION {") && kept.endsWith("RNDabc123"))
    }

    @Test fun theTextOfLiveCitationsAHostKeepsIsNeverRewritten() {
        // Google Docs keeps Zotero's citations as links: the add-on hands their text over as "shown"
        val doc = "Rain (Okafor et al., 2018) and sun (Tanaka, 2017).\n\nReferences\n\nOkafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67.\n\nTanaka, H. (2018). The slow archive. Harbour Lane Press."
        val rules = EditorRules { _ -> ListLibrary(BibTex.parse(Samples.BIB)) to emptyList() }
        val free = list(rules.answer(mapOf("op" to "check", "text" to doc, "style" to "APA7")), "corrections").map { it["old"] as String }
        assertTrue(free.toString(), free.any { "Okafor et al., 2018" in it })
        val kept = list(rules.answer(mapOf("op" to "check", "text" to doc, "style" to "APA7", "shown" to listOf("(Okafor et al., 2018)"))), "corrections").map { it["old"] as String }
        assertFalse(kept.toString(), kept.any { "Okafor et al., 2018" in it })
        assertTrue(kept.toString(), kept.any { "Tanaka, 2017" in it })
    }

    @Test fun nothingIsWrittenAndABrokenLibraryIsSaid() {
        val dir = Files.createTempDirectory("euref-broken").toFile()
        File(dir, "library.json").writeText("[{not json")
        val before = File(dir, "library.json").readText()
        val a = ask(EditorDesk(dir), "op" to "hello")
        assertEquals(0, a["works"]); assertTrue((a["notes"] as List<*>).single().toString().contains("cannot be read"))
        assertEquals(before, File(dir, "library.json").readText())
        assertEquals(listOf("library.json"), dir.list()!!.toList())
        dir.deleteRecursively()
    }

    @Test fun zoteroIsAskedOnlyWhenTheRequestSaysSo() {
        val asked = ArrayList<String>()
        val desk = EditorDesk(shelf(), zotero = { a -> asked += a; null })
        ask(desk, "op" to "search", "q" to "slow archive")
        assertTrue(asked.isEmpty())
        val a = ask(desk, "op" to "search", "q" to "slow archive", "zotero" to true)
        assertFalse(asked.isEmpty())
        assertTrue((a["notes"] as List<*>).single().toString().contains("Zotero"))
        assertEquals(1, list(a, "works").size)                         // the window's library still answers
    }

    @Test fun theHelperSpeaksOneLineEachWay() {
        val input = ByteArrayInputStream("{\"op\":\"hello\",\"n\":3}\nnot json\n{\"op\":\"nope\"}\n".toByteArray())
        val out = ByteArrayOutputStream()
        EditorHelper.run(shelf(), input, PrintStream(out), zotero = { null }, exit = false)
        val lines = out.toString("UTF-8").trim().lines()
        assertEquals(3, lines.size)
        val first = Json.obj(Json.parse(lines[0]))!!
        assertEquals(true, first["ok"]); assertEquals(3.0, first["n"]); assertEquals(7.0, first["works"])
        assertEquals("bad request", Json.obj(Json.parse(lines[1]))!!["error"])
        assertEquals("unknown", Json.obj(Json.parse(lines[2]))!!["error"])
        assertNull(Json.obj(Json.parse(lines[2]))!!["n"])
    }
}
