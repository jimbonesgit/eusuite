package com.eumeter.eureferences

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Our processor beside Zotero's, on made-up works of every kind. It runs only where EUREF_CITEPROC names a citeproc.js
 * (with EUREF_STYLES and EUREF_LOCALES, the folders of styles and locales); that program is run from outside and is not
 * part of this repository. What it finds goes to EUREF_REPORT, or to the output.
 */
class CslOracleTest {
    private val works: List<Map<String, Any?>> = Json.list(Json.parse(File("src/test/csl/works.json").let { if (it.exists()) it else File("eureferences-core/src/test/csl/works.json") }.readText())).map { LiveField.strings(Json.obj(it)!!) }
    private val by = works.associateBy { Json.text(it["id"]) }

    private fun c(vararg x: CslCite, note: Int = 0) = CslCluster(x.toList(), note)
    private fun p(id: String, loc: String = "", label: String = "page", pre: String = "", suf: String = "", no: Boolean = false, only: Boolean = false) = CslCite(id, loc, label, pre, suf, no, only)
    /** A document as people write one: repeats, pages, several at once, signs before and after. */
    private val paper = listOf(
        c(p("journal")), c(p("journal")), c(p("journal", "350")), c(p("journal", "350")), c(p("journal", "351-355")), c(p("bookone", "14")), c(p("journal", "347")),
        c(p("journal1"), p("journal2")), c(p("journal2"), p("journal1"), p("journal8")), c(p("bookone", "2", "chapter")), c(p("chapter", pre = "see ", suf = ", with care")), c(p("s1"), p("s2"), p("s3")), c(p("s4"), p("s1", "3"), p("s2")),
        c(p("s5")), c(p("s6"), p("s7")), c(p("s8")), c(p("s9")), c(p("bookorg", "3", "section")), c(p("web"), p("webnone")), c(p("journal", no = true)), c(p("journal", "12", no = true)), c(p("nvan")), c(p("nndp"), p("ndrop")), c(p("thesis", "45", pre = "cf. ")), c(p("nodate")), c(p("nodate", "7, 9")),
        c(p("journal8")), c(p("journal8", "212")), c(p("journal22")), c(p("tshort")), c(p("tshort", "4")), c(p("journal1", "5", "paragraph")), c(p("journal"), p("journal1"), p("journal2"), p("journal8")), c(p("dorig")), c(p("case", "40")), c(p("report"), p("pamphlet")), c(p("tquestion")), c(p("bookedited"), p("bookeditor1")),
    )

    /** "text" with each letter's look, so that two ways of writing the same markup are the same. */
    private fun seen(html: String): Pair<String, String> {
        val text = StringBuilder(); val look = StringBuilder(); val open = ArrayList<Pair<String, Char>>()
        var i = 0; val s = html.replace("&#38;", "&").replace("&amp;", "&").replace("&#60;", "<\u0001").replace("&lt;", "<\u0001").replace("&#62;", ">").replace("&gt;", ">").replace("&quot;", "\"").replace('\u00A0', ' ').replace("\u200B", "").replace("\u2060", "")
        while (i < s.length) {
            if (s[i] == '<' && i + 1 < s.length && s[i + 1] != '\u0001') {
                val e = s.indexOf('>', i); val t = s.substring(i + 1, e); i = e + 1
                if (t.startsWith("/")) { val n = open.indexOfLast { it.first == t.drop(1) }; if (n >= 0) open.removeAt(n); if (t == "/div") { text.append(' '); look.append(' ') } }
                else open += t.substringBefore(' ') to when { t.startsWith("i") -> 'i'; t.startsWith("b") -> 'b'; "small-caps" in t -> 'c'; "underline" in t -> 'u'; t.startsWith("sup") -> '^'; t.startsWith("sub") -> '_'; else -> ' ' }
                continue
            }
            if (s[i] == '\u0001') { i++; continue }
            val l = open.map { it.second }.filter { it != ' ' }.toSet().sorted().joinToString(""); text.append(s[i]); look.append(if (s[i].isWhitespace() || l.isEmpty()) '.' else if (l.length == 1) l[0] else '#'); i++
        }
        val keep = text.indices.filter { !(text[it].isWhitespace() && (it == 0 || text[it - 1].isWhitespace())) }
        return keep.map { if (text[it].isWhitespace()) ' ' else text[it] }.joinToString("").trim() to keep.map { look[it] }.joinToString("").trim()
    }

    @Test fun beside() {
        val proc = System.getenv("EUREF_CITEPROC"); assumeTrue(proc != null); val styles = File(System.getenv("EUREF_STYLES")); val locales = File(System.getenv("EUREF_LOCALES"))
        val names = (System.getenv("EUREF_ONLY")?.split(',') ?: styles.listFiles()!!.filter { it.extension == "csl" }.map { it.nameWithoutExtension }.sorted()); val langs = listOf("") + (System.getenv("EUREF_LANGS")?.split(',')?.filter { it.isNotEmpty() } ?: emptyList())
        val dialects = Json.obj(Json.obj(Json.parse(File(locales, "locales.json").readText()))!!["primary-dialects"])!!.entries.associate { it.key.toString() to Json.text(it.value) }
        val tmp = File.createTempFile("euref", ".json"); val ans = File.createTempFile("euref", ".json")
        val runs = ArrayList<Map<String, Any?>>()
        for (n in names) for (l in langs) {
            runs += mapOf("name" to "$n|$l|each", "style" to n, "lang" to l, "each" to true)
            runs += mapOf("name" to "$n|$l|paper", "style" to n, "lang" to l, "clusters" to paper.map { c -> mapOf("note" to c.note.toDouble(), "cites" to c.cites.map { x -> mapOf("id" to x.id, "locator" to x.locator, "label" to (if (x.locator.isEmpty()) "" else x.label), "prefix" to x.prefix, "suffix" to x.suffix, "withoutNames" to x.withoutNames, "onlyNames" to x.onlyNames) }) })
            runs += mapOf("name" to "$n|$l|all", "style" to n, "lang" to l, "clusters" to works.map { mapOf("cites" to listOf(mapOf("id" to it["id"]))) })
        }
        tmp.writeText(Json.write(mapOf("works" to works, "dialects" to dialects, "runs" to runs)))
        val script = File("src/test/csl/oracle.js").let { if (it.exists()) it else File("eureferences-core/src/test/csl/oracle.js") }
        val p = ProcessBuilder(System.getenv("EUREF_NODE") ?: "node", script.path, proc, styles.path, locales.path, tmp.path, ans.path).redirectErrorStream(true).start(); val said = p.inputStream.bufferedReader().readText(); check(p.waitFor() == 0) { said.take(3000) }
        val answer = Json.obj(Json.parse(ans.readText()))!!; tmp.delete(); ans.delete()
        val held = HashMap<String, CslLocale?>(); fun file(l: String): CslLocale? = held.getOrPut(l) { listOf(l, dialects[l], dialects[l.substringBefore('-')]).filterNotNull().map { File(locales, "locales-$it.xml") }.firstOrNull { it.exists() }?.let { CslLocale.parse(it.readText()) } }
        val out = StringBuilder(); val table = StringBuilder(); var all = 0; var ok = 0; var okLook = 0; val show = System.getenv("EUREF_SHOW")?.toInt() ?: 1000
        for (n in names) for (l in langs) {
            val style = CslStyle.parse(File(styles, "$n.csl").readText()); val lang = l.ifEmpty { style.lang.ifEmpty { "en-US" } }
            var a = 0; var o = 0; var k = 0
            fun same(what: String, theirs: String, ours: Rich) {
                val x = seen(theirs)
                // a raised letter of a language's own ("nᵒ") is written by them as a small "o" set higher: the same on paper
                val y = seen(ours.html()).let { (t, l) -> val k = t.map { "ᵉᵒʳˢᵈᵃᵐᵗ".indexOf(it) }; t.mapIndexed { i, c -> if (k[i] < 0) c else "eorsdamt"[k[i]] }.joinToString("") to l.mapIndexed { i, c -> if ((k.getOrNull(i) ?: -1) < 0) c else '^' }.joinToString("") }; a++
                val t = x.first == y.first; if (t) o++; if (t && x.second == y.second) k++
                if (!t) { if (a - o <= show) out.append("$n $l $what\n   Z ${x.first}\n   E ${y.first}\n") } else if (x.second != y.second && a - k <= show) out.append("$n $l $what LOOK\n     ${x.first}\n   Z ${x.second}\n   E ${y.second}\n")
            }
            fun engine() = CslEngine(style, CslWords(lang, style.locales, file(lang), file("en-US"))) { by[it] }
            val each = Json.list(answer["$n|$l|each"])
            for ((i, w) in works.withIndex()) { val id = Json.text(w["id"]); val z = Json.obj(each[i])!!; z["failed"]?.let { out.append("$n $l $id: they failed: $it\n") }
                val e = engine().write(listOf(c(p(id)))); same("cite $id", Json.text(Json.list(z["citations"]).firstOrNull()), e.citations[0]); Json.list(z["entries"]).firstOrNull()?.let { same("entry $id", Json.text(Json.list(it)[1]), e.entries[0].text) } }
            for ((kind, cl) in listOf("paper" to paper, "all" to works.map { c(p(Json.text(it["id"]))) })) {
                val z = Json.obj(answer["$n|$l|$kind"])!!; z["failed"]?.let { out.append("$n $l $kind: they failed: $it\n") }
                val e = engine().write(cl); val zc = Json.list(z["citations"]); for (i in cl.indices) same("$kind #$i ${cl[i].cites.joinToString("+") { it.id }}", Json.text(zc.getOrNull(i)), e.citations[i])
                val ze = Json.list(z["entries"]).map { Json.list(it) }; val oz = ze.joinToString(" ") { Json.text(it[0]) }; val oe = e.entries.joinToString(" ") { it.id }; a++; if (oz == oe || ze.isEmpty() && style.bibliography == null) { o++; k++ } else out.append("$n $l $kind ORDER\n   Z $oz\n   E $oe\n")
                val mine = e.entries.associateBy { it.id }; for (x in ze) mine[Json.text(x[0])]?.let { same("$kind entry ${x[0]}", Json.text(x[1]), it.text) }
            }
            table.append("| $n ${if (l.isEmpty()) "" else "($l)"} | $a | ${"%.1f".format(100.0 * o / a)} % | ${"%.1f".format(100.0 * k / a)} % |\n"); all += a; ok += o; okLook += k
        }
        table.append("| all | $all | ${"%.2f".format(100.0 * ok / all)} % | ${"%.2f".format(100.0 * okLook / all)} % |\n")
        System.getenv("EUREF_REPORT")?.let { File(it).writeText(table.toString() + "\n" + out) } ; println(table)
    }
}
