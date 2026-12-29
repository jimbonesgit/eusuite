package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** THE NINTH WALK OF 2026-12-27, KEPT: its findings on whose words a citation's are (2) and on pasted lists (6). 1, 3 and 5 are in [FirstMeetingTest]. Every work and name here is made up. */
class WalkNineCoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun z(n: Int) = "http://zotero.org/users/1/items/ABCD${2222 + n}"
    private fun csl(title: String, who: String = "Berg, Ada", year: Int = 2019): Map<String, Any?> = linkedMapOf("type" to "article-journal", "title" to title, "container-title" to "Journal of Shores", "volume" to "3", "page" to "10-20",
        "author" to listOf(mapOf("family" to who.substringBefore(","), "given" to who.substringAfter(", "))), "issued" to mapOf("date-parts" to listOf(listOf(year.toDouble()))))
    private fun item(n: Int, title: String, who: String = "Berg, Ada", year: Int = 2019) = LiveItem(mapOf("id" to n.toDouble(), "uris" to listOf(z(n)), "itemData" to csl(title, who, year)))
    private fun cited(shown: String, vararg i: LiveItem) = LiveCitation.of(i.toList(), Styled(shown))
    private val a = item(1, "Mud and memory"); private val b = item(2, "Another shore entirely", "Lee, Bo"); private val c = item(3, "The third tide of all", "Okoro, Chi", 2020)
    private val rules = EditorRules { ListLibrary(emptyList()) to emptyList() }
    private fun f(code: String, shown: String) = "<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText xml:space=\"preserve\">${Xml.escaped(code)}</w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:t>${Xml.escaped(shown)}</w:t></w:r><w:r><w:fldChar w:fldCharType=\"end\"/></w:r>"
    private fun packed(body: String): ByteArray { val out = java.io.ByteArrayOutputStream(); java.util.zip.ZipOutputStream(out).use { zz -> for ((nm, d) in listOf("[Content_Types].xml" to "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"xml\" ContentType=\"application/xml\"/></Types>", "_rels/.rels" to "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>",
        "word/document.xml" to "<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>$body<w:sectPr/></w:body></w:document>")) { zz.putNextEntry(java.util.zip.ZipEntry(nm)); zz.write(d.toByteArray()); zz.closeEntry() } }; return out.toByteArray() }
    private fun p(c: LiveCitation, shown: String, code: String = LiveField.code(c)) = "<w:p><w:r><w:t xml:space=\"preserve\">A sentence. </w:t></w:r>${f(code, shown)}</w:p>"
    private val mine = "(Berg, 2019, my own words)"

    // ── 2a: the saved file ──────────────────────────────────────────────

    @Test fun theSavedFileKnowsACitationByWhatItsCodeSaysAndSaysNothingWhereItCannotKnow() {
        val x = cited("(Berg, 2019)", a); val y = cited("(Lee, 2019)", b); val dir = tmp.newFolder(); val desk = EditorDesk(tmp.newFolder())
        val cx = LiveField.code(x).trim(); val cy = LiveField.code(y).trim()
        /** The answer's field [k]: it must be left, named with the words that stand, and never given back as a program wrote it unless that is said not to be known. */
        fun left(name: String, codes: List<String>, k: Int, exact: Boolean, vararg more: Pair<String, Any?>) { val r = desk.answer(mapOf("op" to "restyle", "style" to "IEEE", "codes" to codes) + more); assertEquals("$name: $r", true, r["ok"])
            val f = (r["fields"] as List<*>)[k] as Map<*, *>; val l = (r["left"] as List<*>).map { it.toString() }
            assertEquals("$name: left $l", true, f["left"]); assertTrue("$name: named $l", l.any { "by hand" in it })
            if (exact) { assertEquals(name, mine, f["shown"]); assertEquals(name, true, f["known"]); assertEquals("$name: and only that one $l", 1, l.size) } else assertEquals("$name: what stands there is not known, and that is said", false, f["known"]) }
        val one = File(dir, "one.docx").also { it.writeBytes(packed(p(x, mine) + p(y, "(Lee, 2019)"))) }
        val md = "A sentence\\. $mine\n\nA sentence\\. (Lee, 2019)\n"
        left("the same code", listOf(cx, cy), 0, true, "path" to one.path, "md" to md)
        // the code as the editor hands it differs from the file's by blanks, or by how its JSON is written down
        left("two blanks after ADDIN", listOf(cx.replaceFirst("ADDIN ", "ADDIN  "), cy), 0, true, "path" to one.path, "md" to md)
        left("a blank after each comma of its JSON", listOf(cx.replace("\",\"", "\", \""), cy), 0, true, "path" to one.path, "md" to md)
        left("/ written as \\/", listOf(cx.replace("/", "\\/"), cy), 0, true, "path" to one.path, "md" to md)
        left("the same, and no text beside the file", listOf(cx.replace("/", "\\/"), cy), 0, true, "path" to one.path)
        // the code in two runs, as Word writes long ones, my words in a run of their own
        val cut = LiveField.code(x).length / 2; val split = "<w:p><w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText xml:space=\"preserve\">${Xml.escaped(LiveField.code(x).substring(0, cut))}</w:instrText></w:r><w:r><w:instrText xml:space=\"preserve\">${Xml.escaped(LiveField.code(x).substring(cut))}</w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:t>(Berg, 2019, </w:t></w:r><w:r><w:t xml:space=\"preserve\">my own words)</w:t></w:r><w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p>"
        left("the code in two runs", listOf(cx, cy), 0, true, "path" to File(dir, "split.docx").also { it.writeBytes(packed(split + p(y, "(Lee, 2019)"))) }.path, "md" to md)
        // one code twice in the file (a citation copied in Word), my words in the second; the first copy was deleted since the save:
        // the file cannot say which of its two stands, and the text answers
        val two = File(dir, "two.docx").also { it.writeBytes(packed(p(x, "(Berg, 2019)") + p(y, "(Lee, 2019)") + p(x, mine))) }
        left("a copy deleted since the save", listOf(cy, cx), 1, false, "path" to two.path, "md" to "A sentence\\. (Lee, 2019)\n\nA sentence\\. $mine\n")
        left("both copies still there", listOf(cx, cy, cx), 2, true, "path" to two.path, "md" to "A sentence\\. (Berg, 2019)\n\nA sentence\\. (Lee, 2019)\n\nA sentence\\. $mine\n")
        // (both copies reading alike, one deleted: the file does say what stands)
        val alike = File(dir, "alike.docx").also { it.writeBytes(packed(p(x, mine) + p(y, "(Lee, 2019)") + p(x, mine))) }
        left("a copy deleted, both read alike", listOf(cy, cx), 1, true, "path" to alike.path, "md" to "A sentence\\. (Lee, 2019)\n\nA sentence\\. $mine\n")
        // the path names another saved document, without this citation: the text is asked about it
        val other = File(dir, "other.docx").also { it.writeBytes(packed(p(y, "(Lee, 2019)"))) }
        left("another document's file", listOf(cx, cy), 0, false, "path" to other.path, "md" to md)
        // and with no text either, nothing can be known of it: nothing is written, and that is said
        for ((name, path) in listOf("another document's file, no text" to other.path, "a file with none of them, no text" to File(dir, "none.docx").also { it.writeBytes(packed("<w:p/>")) }.path, "no file at all, no text" to File(dir, "gone.docx").path)) {
            val r = desk.answer(mapOf("op" to "restyle", "style" to "IEEE", "codes" to listOf(cx, cy), "path" to path)); assertEquals("$name: $r", false, r["ok"]); assertTrue(r["error"].toString(), "Nothing was written" in r["error"].toString()) }
        // a citation put in since the save, standing in the text as it was written, is written again with the rest
        val z3 = cited("(Okoro, 2020)", c); val r = desk.answer(mapOf("op" to "restyle", "style" to "IEEE", "codes" to listOf(cx, cy, LiveField.code(z3).trim()), "path" to one.path, "md" to md + "\nA sentence\\. (Okoro, 2020)\n"))
        assertEquals(1, (r["left"] as List<*>).size); assertTrue(((r["fields"] as List<*>)[2] as Map<*, *>)["left"] != true)
    }

    // ── 2b: the whole text alone ────────────────────────────────────────

    @Test fun aBracketSpeaksOfACitationByItsNamesAloneToo() {
        val y = listOf(cited("(Berg, 2019)", a), cited("(Lee, 2019)", b), cited("(Okoro, 2020)", c)); val list = "References\nBerg, A. (2019). Mud and memory.\nLee, B. (2019). Another shore entirely.\nOkoro, C. (2020). The third tide of all.\n"
        fun doc(hand: String, before: String = "", after: String = "", end: String = "") = "${before}Mud stays $hand. ${after}Maps lie (Lee, 2019). Tides turn (Okoro, 2020). $end\n$list"
        fun left(text: String): Pair<List<String>, List<Map<*, *>>> { val r = rules.answer(mapOf("op" to "restyle", "style" to "IEEE", "codes" to y.map { LiveField.code(it).trim() }, "text" to text)); assertEquals(r.toString(), true, r["ok"]); return (r["left"] as List<*>).map { it.toString() } to (r["fields"] as List<*>).map { it as Map<*, *> } }
        val old = "A co-author typed (Berg, 2019) here. "
        for (hand in listOf("(Berg, 2021)", "(Berg, in press)", "(Berg, forthcoming)", "(Berg)", "(see Berg)", "(Berg et al., 2019)", "(Berg, 2019, p. 4)")) for ((where, text) in listOf("alone" to doc(hand), "old words typed before" to doc(hand, before = old), "right after" to doc(hand, after = old), "at the end" to doc(hand, end = old.trim()))) {
            val (l, f) = left(text); assertEquals("$hand, $where: left $l", true, f[0]["left"]); assertEquals("$hand, $where", false, f[0]["known"]); assertTrue("$hand, $where: the others are written $l", f[1]["left"] != true && f[2]["left"] != true) }
        // untouched, with a name of its own typed elsewhere in a bracket that speaks of another year's work by other words: written
        left(doc("(Berg, 2019)", end = "As the tide tables show (Okafor and Berg, 1987).")).let { (l, _) -> assertTrue(l.toString(), l.isEmpty()) }
    }

    // ── 2c: where nothing can be known ──────────────────────────────────

    @Test fun whereNothingCanBeKnownNothingIsWrittenAndThatIsSaid() {
        val y = listOf(cited("(Berg, 2019)", a), cited("(Lee, 2019)", b)).map { LiveField.code(it).trim() }
        val r = rules.answer(mapOf("op" to "restyle", "style" to "IEEE", "codes" to y, "blind" to true)); assertEquals(false, r["ok"]); assertTrue(r["error"].toString(), "Nothing was written" in r["error"].toString()); assertFalse("fields" in r)
        assertEquals(false, rules.answer(mapOf("op" to "publish", "style" to "IEEE", "codes" to y, "blind" to true))["ok"])
    }

    @Test fun inAVeryLongDocumentACitationABracketOfThePersonsSpeaksOfIsLeft() {
        for (n in listOf(2100, 2600)) { val forms = (0 until n).map { "[${it % 40 + 1}]" }; val k = n / 2; val num = k % 40 + 1
            fun text(hand: String, extra: String) = buildString { for (i in 0 until n) { append("Point $i stands ").append(if (i == k) hand else forms[i]).append(". "); if (i == k - 3) append(extra) } }
            assertTrue("$n: words typed in, the old words typed three sentences before", k in HandWords.changed(text("[$num, my own words]", "I typed [$num] myself. "), forms))
            assertTrue("$n: words typed in", k in HandWords.changed(text("[$num, my own words]", ""), forms))
            // and nothing typed: nothing left
            assertEquals("$n: untouched", emptySet<Int>(), HandWords.changed(text(forms[k], ""), forms)) }
    }

    // ── 6: pasted lists ─────────────────────────────────────────────────

    @Test fun whatABracketAfterATitleSaysOfItsEditionIsTheEditionsAndANameInCapitalsIsTheFamilys() {
        fun w(l: String) = RefList.parse(l).work
        w("Durand, C. (2019). La mer inventée (3e édition revue et augmentée). Éditions du Rivage.").let { assertEquals("La mer inventée", it.title); assertEquals("3", it.edition); assertEquals("Éditions du Rivage", it.publisher) }
        w("Berg, A. (2019). Mud and memory (2nd ed., revised and enlarged). Shore Press.").let { assertEquals("Mud and memory", it.title); assertEquals("2", it.edition); assertEquals("Shore Press", it.publisher) }
        w("Durand, C. (2019). La mer inventée (2e éd., t. 3). Éditions du Rivage.").let { assertEquals("La mer inventée", it.title); assertEquals("2", it.edition); assertEquals("3", it.volume) }
        w("Weber, K. (2018). Schlick und Erinnerung (2., überarb. Aufl.). Verlag am Deich.").let { assertEquals("Schlick und Erinnerung", it.title); assertEquals("2", it.edition) }
        // an edition with no number
        w("Berg, A. (2019). Mud and memory (Rev. ed.). Shore Press.").let { assertEquals("Mud and memory", it.title); assertEquals("Rev. ed.", it.edition); assertEquals("Shore Press", it.publisher) }
        w("森彩 (2019)『岸辺の地図』（改訂版）港出版").let { assertEquals("岸辺の地図", it.title); assertEquals("改訂版", it.edition); assertEquals("港出版", it.publisher) }
        // brackets that say nothing of an edition are the title's
        assertEquals("Mud (and what it remembers)", w("Berg, A. (2019). Mud (and what it remembers). Shore Press.").title)
        // a family name in capitals
        w("MOREAU Inès, « La côte et ses cartes », Revue des rivages, vol. 12, n° 3, 2018, p. 45-67.").let { assertEquals("Moreau", it.authors.single().family); assertEquals("Inès", it.authors.single().given); assertEquals("La côte et ses cartes", it.title); assertEquals("12", it.volume) }
        assertEquals(Person("Smith", "J. A."), Names.parseList("J. A. Smith").first.single()); assertEquals(Person("Jones", "Mary"), Names.parseList("Mary Jones").first.single())
        // a thesis that says it was not published
        w("Weber, K. (2018). Schlick und Erinnerung [Unpublished doctoral dissertation]. University of Hull.").let { assertEquals("thesis", it.type); assertEquals("Schlick und Erinnerung", it.title); assertEquals("University of Hull", it.publisher) }
    }
}
