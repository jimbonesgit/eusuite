package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Random

/**
 * WHOSE WORDS A CITATION'S ARE (docs/EUREFERENCES.md "Whose words a citation's are"), by generated documents and not by the
 * examples of a walk: across the styles we write, citations with pages, words before and after, the name left out, several
 * works and year letters, each document once as the program wrote it and once with a person's words in one citation, in
 * each place of it. As written it is rewritten. Changed it is left and named. Never the other way round.
 */
class HandWordsTest {
    private val styles = listOf("APA7", "HARVARD", "CHICAGO", "MLA", "VANCOUVER", "IEEE")
    private val people = listOf("Berg, Ada", "Berg, Ada", "Lee, Bo", "Okoro, Chi", "Durand, Claire", "Mori, Aya", "Berg, Ada")
    private val years = listOf(2019, 2019, 2019, 2020, 2021, 2018, 2021)
    private val titles = listOf("Mud and memory", "Tides of the lower coast", "Another shore entirely", "Maps that lie about rivers", "La mer inventée de nouveau", "Silt, salt and the long shore", "Harbours without ships")

    private fun csl(n: Int): Map<String, Any?> = linkedMapOf("id" to "w$n", "type" to "article-journal", "title" to titles[n], "container-title" to "Journal of Shores", "volume" to "${n + 3}", "page" to "${10 + n}-${20 + n}",
        "author" to listOf(mapOf("family" to people[n].substringBefore(","), "given" to people[n].substringAfter(", "))), "issued" to mapOf("date-parts" to listOf(listOf(years[n].toDouble()))))
    private fun item(n: Int, more: Map<String, Any?> = emptyMap()) = LiveItem(linkedMapOf<String, Any?>("id" to (n + 1).toDouble(), "uris" to listOf("http://zotero.org/users/1/items/ABCD${2222 + n}"), "itemData" to csl(n)) + more)
    /** Written by the program's own rules, and by the CSL styles themselves: both are tried. */
    private val own = EditorRules { ListLibrary(emptyList()) to emptyList() }; private val shipped = Styles(StyleFolder(null)); private val csl = EditorRules(styles = { shipped }) { ListLibrary(emptyList()) to emptyList() }
    private var rules = own

    private class Answer(val shown: List<String>, val codes: List<String>, val left: List<String>, val list: List<String>)
    private fun restyle(style: String, codes: List<String>, vararg more: Pair<String, Any?>): Answer {
        val r = rules.answer(mapOf("op" to "restyle", "style" to style, "codes" to codes) + more); assertEquals(r.toString(), true, r["ok"])
        val f = (r["fields"] as List<*>).map { it as Map<*, *> }
        return Answer(f.map { it["shown"].toString() }, f.map { it["code"].toString() }, (r["left"] as List<*>).map { it.toString() }, ((r["list"] as Map<*, *>)["plain"].toString()).split('\n').filter { it.isNotBlank() })
    }
    private fun md(s: String) = s.split('\n').joinToString("\n\n") { l -> l.replace(Regex("([\\\\*_`\\[\\]#<>{}])"), "\\\\$1") }

    /** What a person does to a citation: [0] its name, [1] what stands there after it. Null where it cannot be done to this one. */
    private fun hands(shown: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>(); if (shown.length < 3) return out
        val open = shown.first(); val close = shown.last(); val bracket = open in "([" && close in ")]"; val inner = if (bracket) shown.substring(1, shown.length - 1) else shown
        fun wrap(s: String) = if (bracket) "$open$s$close" else s
        out += "words at its end" to wrap("$inner, my own words")
        out += "words at its beginning" to wrap("as argued in $inner")
        out += "pages typed in" to wrap("$inner, 45–47")
        out += "a colon and a page" to wrap("$inner: 45")
        if (inner.contains("; ") || inner.contains(", ")) out += "words in its middle" to wrap(inner.replaceFirst(Regex("[;,] "), " and, as I read it, "))
        if (Regex("\\d{4}").containsMatchIn(inner)) { out += "a letter after its year" to wrap(inner.replaceFirst(Regex("(\\d{4})[a-z]?"), "$1z")); if (bracket) Regex("^(\\p{L}[^,()]*?),? (\\d{4}[a-z]?)$").find(inner)?.let { m -> out += "the name taken out of the brackets" to "${m.groupValues[1]} $open${m.groupValues[2]}$close"; out += "its year alone" to wrap(m.groupValues[2]); out += "its comma gone" to wrap("${m.groupValues[1]} ${m.groupValues[2]}") } }
        out += "all of it typed over" to "as the tide tables once showed"
        return out.filter { it.second != shown }
    }

    private class Doc(val style: String, val codes: List<String>, val shown: List<String>, val list: List<String>)
    private fun document(r: Random): Doc { while (true) made(r)?.let { return it } }
    /** Null where the style has nothing to show for one of them (MLA with the name left out and no page): another is made. */
    private fun made(r: Random): Doc? {
        val style = styles[r.nextInt(styles.size)]; val n = 2 + r.nextInt(6)
        val first = (0 until n).map {
            val items = (0..if (r.nextInt(4) == 0) 1 + r.nextInt(2) else 0).map { r.nextInt(titles.size) }.distinct().map { w ->
                val more = LinkedHashMap<String, Any?>()
                when (r.nextInt(7)) { 0 -> { more["locator"] = "${4 + r.nextInt(90)}"; more["label"] = "page" }; 1 -> { more["locator"] = "${2 + r.nextInt(9)}"; more["label"] = "chapter" }; 2 -> more["prefix"] = "see"; 3 -> more["suffix"] = "for the coast"; 4 -> more["suppress-author"] = true; else -> {} }
                item(w, more)
            }
            LiveField.code(LiveCitation.of(items, Styled("x"))).trim()
        }
        val a = restyle(style, first); if (a.left.isNotEmpty() || a.shown.any { it.isBlank() }) return null
        return Doc(style, a.codes, a.shown, a.list)
    }
    private val headings = listOf("References", "Notes and references", "Works the argument rests on", "")
    /** The document as its text: a sentence for each citation, what stands in it given by [at], then the list under [heading] or under none. */
    private fun text(d: Doc, heading: String, typed: Map<Int, String> = emptyMap(), at: (Int) -> String = { d.shown[it] }): String = buildString {
        for (k in d.shown.indices) { typed[k]?.let { append("Before it I typed $it myself.\n") }; append("The ${k + 1}. point of the argument stands ${at(k)}.\n") }
        typed[-1]?.let { append("And after them all I typed $it myself.\n") }
        if (heading.isNotEmpty()) append(heading).append('\n'); for (l in d.list) append(l).append('\n')
    }
    /** A citation that the document's text can speak of: not a raised number alone. */
    private fun seen(shown: String) = !HandWords.squash(shown).all { it.isDigit() || it == ',' || it == '-' || it == '–' }
    private fun tokens(s: String) = Regex("\\p{N}+|\\p{L}{3,}").findAll(s).map { it.value }.toSet()

    /** One failure of each kind is shown, so that a run says all that is wrong and not one thing twelve times. */
    private val kinds = HashSet<String>()
    private fun case(seed: Long, problems: MutableList<String>) {
        val r = Random(seed); rules = if (seed % 2 == 0L) csl else own; val d = document(r); val other = styles.filter { it != d.style }[r.nextInt(styles.size - 1)]
        fun bad(kind: String, what: String) { if (kinds.add(kind + (rules === csl))) problems += "seed $seed (${d.style} → $other${if (rules === csl) ", CSL" else ""}, ${d.shown}): $what" }
        // 1. AS WRITTEN: every one of them is rewritten, however the list is headed, and by either way of handing the text over
        for (h in headings) for (how in 0..2) {
            val t = text(d, h); val a = when (how) { 0 -> restyle(other, d.codes, "text" to t); 1 -> restyle(other, d.codes, "md" to md(t)); else -> restyle(other, d.codes, "now" to d.shown) }
            if (a.left.any { "by hand" in it }) bad("untouched", "untouched under \"$h\" (way $how), yet left: ${a.left}")
        }
        // 2. CHANGED: left and named, in each place of it, and with the old words typed elsewhere besides
        val k = r.nextInt(d.shown.size)
        for ((name, hand) in hands(d.shown[k])) for (h in headings) for (copy in 0..2) {
            val typed = when (copy) { 0 -> emptyMap(); 1 -> mapOf(k to d.shown[k]); else -> mapOf(-1 to d.shown[k]) }
            val t = text(d, h, typed) { if (it == k) hand else d.shown[it] }
            val exact = restyle(other, d.codes, "now" to d.shown.indices.map { if (it == k) hand else d.shown[it] })
            if (exact.left.count { "by hand" in it } != 1 || exact.codes[k] != d.codes[k]) bad("exact", "$name, told by the editor: left ${exact.left}")
            // (and what is left is given as it stands now, never as it was written: an editor that writes every citation at once writes this too)
            if (exact.shown[k] != hand) bad("stands", "$name (\"$hand\"), told by the editor: given back as \"${exact.shown[k]}\"")
            if (exact.left.count { "by hand" in it } == 1 && !exact.left.first { "by hand" in it }.startsWith("\"$hand\"")) bad("named", "$name: named as ${exact.left}")
            for (asMd in listOf(false, true)) {
                val a = restyle(other, d.codes, (if (asMd) "md" else "text") to (if (asMd) md(t) else t))
                if (!seen(d.shown[k])) continue
                // (said in the plan as what the whole text cannot tell: typed over with words that share nothing with it, its old words typed by hand beside it)
                if (copy != 0 && name == "all of it typed over") continue
                // (and: words put before or after a citation that does not begin or end with a bracket read as the sentence going on)
                if (HandWords.squash(hand).contains(HandWords.squash(d.shown[k]))) continue
                if (a.codes[k] != d.codes[k] || a.shown[k] != d.shown[k]) bad("over $copy " + (if (name.startsWith("the name") || name.startsWith("its year")) name else ""), "$name (\"$hand\") under \"$h\", old words typed $copy: WRITTEN OVER as \"${a.shown[k]}\"; left ${a.left}")
                // and no more are left than the text leaves in doubt: those that read as it did, or speak of its number or year
                val doubt = tokens(d.shown[k]) + tokens(hand)
                for (x in d.shown.indices) if (x != k && a.codes[x] == d.codes[x] && a.shown[x] == d.shown[x] && restyle(other, d.codes).shown[x] != d.shown[x] && d.shown[x] != d.shown[k] && tokens(d.shown[x]).none { it in doubt })
                    bad("too $copy", "$name (\"$hand\") under \"$h\", old words typed $copy: \"${d.shown[x]}\" was left too, which nothing put in doubt; left ${a.left}")
            }
        }
    }

    private val FOUND = listOf(286L, 852L, 1717L)
    @Test fun asWrittenIsRewrittenAndChangedIsLeftAcrossStylesAndPlaces() {
        val problems = ArrayList<String>(); val one = System.getProperty("eurefs.seed")?.toLongOrNull()
        val n = System.getProperty("eurefs.seeds")?.toLongOrNull() ?: 150L
        // (and the cases that three thousand found, kept: a place inside another citation's words; a bracket of a form that stands too often)
        for (seed in if (one != null) listOf(one) else ((1..n).toList() + FOUND).distinct()) { try { case(seed, problems) } catch (e: Throwable) { if (kinds.add(e.toString().take(60))) problems += "seed $seed: $e\n" + e.stackTrace.take(6).joinToString("\n") { "    $it" } }; if (problems.size >= 14) break }
        if (problems.isNotEmpty()) fail("${problems.size} of them:\n" + problems.joinToString("\n"))
    }

    // ── the eighth walk's own examples (2), kept as they were found ─────────────────────────────
    @Test fun theEighthWalksExamples() {
        rules = own; val a = item(0); val b = item(2)
        fun cited(shown: String, vararg i: LiveItem) = LiveField.code(LiveCitation.of(i.toList(), Styled(shown))).trim()
        fun left(codes: List<String>, text: String) = restyle("APA7", codes, "text" to text).left
        val n = listOf(cited("[1]", a), cited("[2]", b)); val entries = "[1] A. Berg, Mud and memory.\n[2] B. Lee, Another shore entirely.\n"
        for (h in listOf("Notes and references\n", "")) {
            assertEquals("the list under \"$h\"", 1, left(n, "Mud stays [1, my own words]. Maps lie [2].\n$h$entries").size)
            assertTrue(left(n, "Mud stays [1]. Maps lie [2].\n$h$entries").isEmpty())
        }
        for (hand in listOf("[1, 45–47]", "[1: 45]")) for (typed in listOf("I typed [1] myself. Mud stays $hand. Maps lie [2].", "Mud stays $hand. I typed [1] myself. Maps lie [2].", "Mud stays $hand. Maps lie [2]. I typed [1] myself."))
            assertTrue("$typed: ${left(n, "$typed\nReferences\n$entries")}", left(n, "$typed\nReferences\n$entries").any { it.startsWith("\"[1]\"") })
        val y = listOf(cited("(Berg, 2019)", a), cited("(Lee, 2019)", b)); val list = "References\nBerg, A. (2019). Mud and memory.\nLee, B. (2019). Another shore entirely.\n"
        for (hand in listOf("Berg (2019)", "(2019)", "(Berg 2019)", "(Berg, 2019a)")) for (typed in listOf("I typed (Berg, 2019) myself. Mud stays $hand. Maps lie (Lee, 2019).", "Mud stays $hand. Maps lie (Lee, 2019). I typed (Berg, 2019) myself."))
            assertTrue("$typed: ${left(y, typed + "\n" + list)}", left(y, typed + "\n" + list).any { it.startsWith("\"(Berg, 2019)\"") })
        // and what is no citation's number casts no doubt on one
        assertTrue(left(n, "Mud stays [1] (Figure 1) and (n = 1). Maps lie [2] [Table 2].\nReferences\n$entries").isEmpty())
        assertTrue(left(y, "Mud stays (Berg, 2019), since the flood (of the same river). Maps lie (Lee, 2019).\n$list").isEmpty())
    }

    // ── the rule's own parts ─────────────────────────────────────────────────────────
    @Test fun aBracketSpeaksOfACitationByItsYearWithItsNameNotByTheYearAlone() {
        // the person's own "(see Lee 2019)" beside two citations of that year: it names neither, and neither is in doubt
        assertEquals(emptySet<Int>(), HandWords.changed("Tides rise (Berg 2019). As others found (see Lee 2019), they fall (Okoro 2019).", listOf("(Berg 2019)", "(Okoro 2019)")))
        // with the first one's name it may be that citation with words typed into it: that one is left, the other is not
        HandWords.changed("Tides rise (Berg 2019). As was found (see Berg 2019, ch. 2), they fall (Okoro 2019).", listOf("(Berg 2019)", "(Okoro 2019)")).let { assertTrue("$it", 0 in it && 1 !in it) }
    }

    @Test fun theCitationsAreLookedForInTheirOrder() {
        // three that read alike, the middle one changed: nobody can say which, all three are left; the fourth is not
        assertEquals(setOf(0, 1, 2), HandWords.changed("One (Berg, 2019). Two (Berg, 2019, my words). Three (Berg, 2019). Four (Lee, 2020).", listOf("(Berg, 2019)", "(Berg, 2019)", "(Berg, 2019)", "(Lee, 2020)")))
        // one between two others, gone: it alone, though its words stand before the first of them
        assertEquals(setOf(1), HandWords.changed("I typed (Lee, 2020) here. One (Berg, 2019). Two, as Lee wrote. Three (Okoro, 2021).", listOf("(Berg, 2019)", "(Lee, 2020)", "(Okoro, 2021)")))
        // a raised number alone is not looked for, and one that is not looked for is never said to be changed
        assertTrue(HandWords.changed("Mud stays.1 Maps lie.2", listOf("1", "2")).isEmpty()); assertTrue(HandWords.changed("Nothing here.", listOf(null, null)).isEmpty())
        // the list is known by the titles it holds, whatever stands above it
        val whole = "Mud stays [1].\nSources of all this\n[1] A. Berg, Mud and memory.\n[2] B. Lee, Another shore entirely.\n"
        assertEquals("Mud stays [1].\nSources of all this", HandWords.withoutList(whole, listOf("Mud and memory", "Another shore entirely")).trimEnd())
        // a title named in a sentence of the text is no list
        val prose = "As Mud and memory has it [1].\nAnd more.\n"; assertEquals(prose, HandWords.withoutList(prose, listOf("Mud and memory", "Another shore entirely")))
    }
}
