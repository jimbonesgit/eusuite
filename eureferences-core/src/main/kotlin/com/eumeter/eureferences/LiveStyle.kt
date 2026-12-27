package com.eumeter.eureferences

/**
 * LIVE CITATIONS WRITTEN IN A STYLE, wherever they are kept: a Word file's fields ([WordFile.restyled]) or a document
 * open in euoffice, whose fields the editor hands over as their codes ([EditorDesk]). One reckoning for both, so the
 * numbers, the year letters and the list come out the same whichever way a document is restyled.
 */
object LiveStyle {
    /** One citation's new text, or why it is left ([text] null). [up]: plain numbers to be raised by the host. */
    class Out(val text: String?, val up: Boolean = false, val citation: LiveCitation? = null, val why: String = "", /** The same with every look the style gives it, from a CSL style. */ val rich: Rich? = null)

    /** [out] in the order the citations came; [lines] the reference list, in the style's order. */
    class Plan(val out: List<Out>, val lines: List<Styled>, val works: List<Work>, val rich: List<Rich> = emptyList(),
        /** What the library changed in it, in words: citations that follow a work made one with another, and those that say what was corrected there. Never passed over in silence. */ val said: List<String> = emptyList())

    /**
     * [live]: every live citation of the document in its order (all count for numbers and letters); [leave] says why
     * a citation is to be left as it stands (changed by hand), or null. A citation whose work the document does not
     * carry is left too. [library]: the person's own, which knows the works they made one ([ReferenceLibrary.at]).
     */
    fun plan(live: List<LiveCitation>, style: Hand, numbers: NumberForm? = null, notes: List<Int>? = null, library: ReferenceLibrary? = null, leave: (Int) -> String? = { null }): Plan =
        met(live, library).let { m -> if (style is CslHand) csl(live, m, style.numbered(numbers), notes, leave) else ours(live, m, style as Style, numbers ?: NumberForm.SQUARE, leave) }

    /** One work of the document: [work] under a key of its own, so that two works that say the same stay two; [csl] what is written of it, and [own] the work itself. */
    private class Cited(val work: Work, val csl: Map<String, Any?>?, val own: Work)
    private class Met(val usable: List<Boolean>, private val by: Map<LiveItem, Cited>, /** Items that carry what the library says now. */ val fresh: Map<LiveItem, LiveItem>, /** Each item that reads as another work or otherwise than it carries, and why. */ val moved: Map<LiveItem, Pair<Boolean, Work>>, /** Items left as the document has them, though the library has their key for a work that reads otherwise. */ val doubt: Map<LiveItem, Work> = emptyMap()) { fun of(i: LiveItem): Cited = by.getValue(i); val own: Map<Work, Cited> = by.values.associateBy { it.work } }

    /**
     * WHICH CITED ITEMS ARE ONE WORK (docs/EUREFERENCES.md "In a document"; the sixth walk, 1). Two addresses are two
     * works: a citation says which work it means by its address, and nothing here knows better. Two chapters under their
     * book's DOI, a paper and the reply to it, two people's "Introduction" were each written as the other by a rule of
     * likeness that stood here. Items are one when they have an address in common, or when the person's library holds
     * both addresses as one work ([ReferenceLibrary.at]): merged there, by the person.
     *
     * [ZoteroAddress.names] an ITEM (Zotero's, Mendeley's, one of ours). The other addresses, a DOI's page and the made-up
     * one this program wrote for a work it had no name for, only say again what the work says of itself; two items that
     * share one of those are one only where their data agree ([ZoteroAddress.agree]).
     */
    private fun met(live: List<LiveCitation>, library: ReferenceLibrary?): Met {
        val usable = live.map { c -> c.items.all { it.work != null } }
        val items = live.indices.filter { usable[it] }.flatMap { live[it].items }
        val home = IntArray(items.size) { it }
        fun top(i: Int): Int { var x = i; while (home[x] != x) x = home[x]; return x }
        fun join(a: Int, b: Int) { val x = top(a); val y = top(b); if (x != y) home[maxOf(x, y)] = minOf(x, y) }
        val named = HashMap<String, Int>(); val said = HashMap<String, ArrayList<Int>>(); val held = HashMap<Work, Int>(); val whole = HashMap<String, Int>()
        for ((n, i) in items.withIndex()) {
            for (u in i.uris) if (ZoteroAddress.names(u)) { val a = ZoteroAddress.plain(u); named.getOrPut(a) { n }.let { join(it, n) }; library?.at(a)?.let { w -> held.getOrPut(w) { n }.let { join(it, n) } } }
            // (no address at all: only what is the same to the letter)
            if (i.uris.isEmpty()) whole.getOrPut(Json.line(i.csl)) { n }.let { join(it, n) }
        }
        for ((n, i) in items.withIndex()) for (u in i.uris) if (!ZoteroAddress.names(u)) { val l = said.getOrPut(u) { ArrayList(1) }; for (o in l) if (top(o) != top(n) && ZoteroAddress.agree(items[o], i)) join(o, n); if (l.none { items[it].csl == i.csl }) l += n }
        val by = HashMap<LiveItem, Cited>(); val groups = LinkedHashMap<Int, ArrayList<LiveItem>>(); val fresh = HashMap<LiveItem, LiveItem>(); val moved = HashMap<LiveItem, Pair<Boolean, Work>>(); val doubt = HashMap<LiveItem, Work>()
        for ((n, i) in items.withIndex()) groups.getOrPut(top(n)) { ArrayList(1) } += i
        for ((n, g) in groups) {
            // THE LIBRARY SAYS WHAT A WORK IS NOW (the seventh walk, 3): a title corrected there reaches the citations of it when they are written
            // again, with the work they carry; and one that was made one with another there reads as that one, while the citation itself
            // keeps the address and the work it was made with, so that it reads as before once the two are parted again
            val held1 = library?.let { l -> g.firstNotNullOfOrNull { i -> i.uris.map(ZoteroAddress::plain).firstNotNullOfOrNull { u -> if (ZoteroAddress.names(u)) l.at(u) else null } ?: described(i, l) } }
            val csl = held1?.let { library.source(it) ?: CslJson.item(it) }
            val c = if (held1 != null && csl != null) Cited(held1.copy(key = "cited $n"), csl, held1) else g[0].let { Cited(it.work!!.copy(key = "cited $n"), it.csl, it.work) }
            if (held1 == null && library != null) for (i in g) doubted(i, library)?.let { doubt[i] = it }
            for (i in g) { by[i] = c; if (held1 == null || csl == null || visible(i.work!!) == visible(held1)) continue
                val named = i.uris.map(ZoteroAddress::plain).filter(ZoteroAddress::names); val other = named.isNotEmpty() && named.all { library.stoodFor(it) }
                moved[i] = other to held1; if (!other) fresh[i] = LiveItem(i.json + ("itemData" to csl - "custom" + ("id" to Json.text(i.json["id"]).ifEmpty { Json.text(i.csl?.get("id")) }))) }
        }
        return Met(usable, by, fresh, moved, doubt)
    }

    /** The library's work an item means that carries no item's address, by its DOI or its key there, where all it carries agrees. */
    private fun described(i: LiveItem, library: ReferenceLibrary): Work? = i.uris.firstNotNullOfOrNull { u -> ZoteroAddress.said(u, library)?.takeIf { w -> ZoteroAddress.agree(LiveItem.of(w, library), i, byKey = ZoteroAddress.keyed(u)) || i.csl?.let { library.wore(w, it) } == true } }
    /** The library's work that has the key an item was cited by in someone's file, and is not certainly that work: it is left as the document has it, and said ([said]). */
    private fun doubted(i: LiveItem, library: ReferenceLibrary): Work? = i.uris.filter(ZoteroAddress::keyed).firstNotNullOfOrNull { u -> ZoteroAddress.said(u, library) }?.takeIf { w -> visible(w) != visible(i.work!!) }
    /** What a reader sees of a work: the rest (an abstract, a date it was added) is no change worth a word. */
    private fun visible(w: Work) = listOf(w.title, w.authors, w.editors, w.year, w.container, w.volume, w.issue, w.pages, w.publisher, w.edition, w.doi)
    /** What was changed by the library, in words, for the citations that are written ([written]). */
    private fun said(live: List<LiveCitation>, m: Met, written: (Int) -> Boolean): List<String> {
        val out = ArrayList<String>(); val by = LinkedHashMap<Triple<Boolean, String, Work>, Int>(); fun t(w: Work) = "“${w.title.ifEmpty { "(no title)" }.take(90)}”"
        for ((k, c) in live.withIndex()) if (m.usable[k] && written(k)) for (i in c.items) m.moved[i]?.let { (other, w) -> val key = Triple(other, t(i.work!!) + "\n" + (visible(i.work) zip visible(w)).withIndex().filter { (_, p) -> p.first != p.second }.joinToString(", ") { NAMES_OF[it.index] }, w); by[key] = (by[key] ?: 0) + 1 }
        for ((k, n) in by) { val (was, fields) = k.second.split('\n'); val c = if (n == 1) "1 citation" else "$n citations"
            out += if (k.first) "$c of $was ${if (n == 1) "reads" else "read"} as ${t(k.third)} now, because the two were made one in your library. Take that back there and write the citations again, and ${if (n == 1) "it reads" else "they read"} as before."
                else "$c of $was ${if (n == 1) "says" else "say"} what your library says now" + (if (was != t(k.third)) ": ${t(k.third)}" else "") + " ($fields changed there)." }
        val keyed = LinkedHashMap<Pair<String, String>, Int>()
        for ((k, c) in live.withIndex()) if (m.usable[k] && written(k)) for (i in c.items) m.doubt[i]?.let { w -> val key = t(i.work!!) to t(w); keyed[key] = (keyed[key] ?: 0) + 1 }
        for ((k, n) in keyed) out += "${if (n == 1) "1 citation" else "$n citations"} of ${k.first} ${if (n == 1) "was" else "were"} made from a file that has the same key as ${k.second} in your library, which reads otherwise. A key is only a file's name for a work, so ${if (n == 1) "it is" else "they are"} written as the document has ${if (n == 1) "it" else "them"}. If it is that work, cite it again from your library."
        return out
    }
    /**
     * ONE WORK IS WRITTEN ONCE IN A CITATION (the eighth walk, 3a: two works cited together, then made one in the library, read
     * "(Berg, 2019; Berg, 2019, p. 4)"). Of the items of one citation that are one work now, one that says nothing of its own (no
     * page, no words before or after) gives way to another, and two that say the same are one. Two pages of one work stay two.
     * The field keeps every item it had, so the citation reads as before once the two are parted again.
     */
    private fun once(items: List<LiveItem>, m: Met): List<LiveItem> {
        if (items.size < 2) return items
        fun says(i: LiveItem) = listOf(i.place(), i.prefix.trim(), i.suffix.trim(), i.suppressAuthor.toString(), i.authorOnly.toString())
        fun bare(i: LiveItem) = i.place().isEmpty() && i.prefix.isBlank() && i.suffix.isBlank()
        val out = ArrayList<LiveItem>(items.size)
        for ((n, i) in items.withIndex()) {
            val same = items.indices.filter { it != n && (m.of(items[it]) === m.of(i) || m.of(items[it]).own == m.of(i).own) }
            if (same.isEmpty()) { out += i; continue }
            if (same.any { it < n && says(items[it]) == says(i) }) continue
            if (bare(i) && same.any { !bare(items[it]) }) continue
            out += i
        }
        return out
    }
    private val NAMES_OF = listOf("title", "authors", "editors", "year", "journal or book", "volume", "issue", "pages", "publisher", "edition", "DOI")
    private fun LiveCitation.now(m: Met): LiveCitation = if (items.none { it in m.fresh }) this else items.map { m.fresh[it] ?: it }.let { l -> LiveCitation(LinkedHashMap(json).also { it["citationItems"] = l.map { i -> i.json } }, l) }

    /** [notes]: the footnote each citation stands in, 0 in the text; left out, what each citation says of itself. */
    private fun csl(live: List<LiveCitation>, m: Met, hand: CslHand, notes: List<Int>?, leave: (Int) -> String?): Plan {
        val at = live.indices.filter { m.usable[it] }
        val c = hand.compose(at.map { k -> once(live[k].items, m).map { i -> CslHand.Said(m.of(i).work, Json.text(i.json["locator"]), Json.text(i.json["label"]).ifEmpty { "page" }, i.prefix, i.suffix, i.suppressAuthor, i.authorOnly) } },
            notes = at.map { notes?.get(it) ?: live[it].note }) { m.own[it]?.csl }
        val out = live.mapIndexed { k, l ->
            if (!m.usable[k]) return@mapIndexed Out(null, why = "its work is not in the document")
            leave(k)?.let { return@mapIndexed Out(null, why = it) }
            val r = c.citations[at.indexOf(k)]; if (r.isEmpty) return@mapIndexed Out(null, why = "nothing to show in ${hand.label}, left as written")
            val up = CslHand.raised(r); Out(r.text, up, l.now(m).reading(r.styled(), up), rich = r)
        }
        return Plan(out, c.entries.map { it.second.styled() }, c.entries.map { (w, _) -> m.own[w]?.own ?: w }, c.entries.map { it.second }, said(live, m) { out[it].text != null })
    }

    private fun ours(live: List<LiveCitation>, met: Met, style: Style, numbers: NumberForm, leave: (Int) -> String?): Plan {
        val usable = met.usable
        val ordered = live.indices.filter { usable[it] }.flatMap { live[it].items }.map { met.of(it).work }.distinct()
        val number = ordered.withIndex().associate { it.value to it.index + 1 }
        val letter = HashMap<Work, String>()
        if (!style.numeric && style != Style.MLA) ordered.groupBy { Formatter.authorsInText(it, style) + "|" + it.year }.values.filter { it.size > 1 }
            .forEach { g -> g.sortedBy { Names.fold(it.title) }.forEachIndexed { i, w -> letter[w] = ('a' + i).toString() } }
        val titled = if (style != Style.MLA) emptySet() else ordered.groupBy { Formatter.authorsInText(it, style) }.values.filter { it.size > 1 }.flatten().toSet()

        val out = live.mapIndexed { k, c ->
            if (!usable[k]) return@mapIndexed Out(null, why = "its work is not in the document")
            leave(k)?.let { return@mapIndexed Out(null, why = it) }
            val its = once(c.items, met); val ws = its.map { met.of(it).work }
            val plainNumbers = style.numeric && its.all { it.place().isEmpty() && it.prefix.isBlank() && it.suffix.isBlank() }
            // Word raises plain numbers with the run's own look; the raised signs of plain text (¹) would be raised twice
            val up = plainNumbers && numbers == NumberForm.SUPERSCRIPT
            val text = if (up) Formatter.numbers(ws.map { number.getValue(it) }).replace(" ", "") else if (plainNumbers) Formatter.numberBracket(Formatter.numbers(ws.map { number.getValue(it) }), numbers) else {
                val bits = its.mapIndexed { i, item ->
                    val w = ws[i]
                    val core = if (item.suppressAuthor && !style.numeric) {
                        if (style == Style.MLA) Formatter.barePages(item.place()) else (w.year?.toString() ?: "n.d.") + (letter[w] ?: w.yearSuffix) + (if (item.place().isEmpty()) "" else ", " + item.place())
                    } else Formatter.inText(w, style, number[w], item.place(), letter[w], withTitle = w in titled)
                    lead(item.prefix) + core + item.suffix.let { if (it.isBlank()) "" else if (it[0].isLetterOrDigit()) " $it" else it }
                }
                if (bits.all { it.isBlank() }) return@mapIndexed Out(null, why = "nothing to show in ${style.label}, left as written")
                Formatter.bracket(bits, style, numbers)
            }
            Out(text, up, c.now(met).reading(Styled(text), up))
        }
        val sorted = if (style.numeric) ordered else ordered.sortedBy(Formatter::sortKey)
        return Plan(out, sorted.map { Formatter.entryStyled(it, style, number[it], letter[it]) }, sorted.map { met.own.getValue(it).own }, said = said(live, met) { out[it].text != null })
    }

    /**
     * Citations whose text names another work of the document than the one they carry, each with the work it carries: what
     * versions before 2026-12-26 wrote where two works had one DOI or were alike. The citation itself was never changed
     * ([LiveCitation.reading] writes the text only), so writing the citations again puts them right. Seen only where the names
     * differ: of two works by one person the text alone does not tell.
     */
    fun misread(live: List<LiveCitation>): List<Pair<Int, Work>> {
        fun name(w: Work) = w.authors.firstOrNull()?.let { " " + Names.fold(it.family) + " " }.orEmpty()
        val names = live.flatMap { it.items }.mapNotNull { it.work }.map(::name).filter { it.isNotBlank() }.toSet()
        return live.withIndex().mapNotNull { (n, c) -> if (c.keep) return@mapNotNull null; val said = " " + Names.fold(c.plain) + " "; val own = c.items.mapNotNull { it.work }.map(::name)
            val lost = c.items.firstOrNull { i -> !i.suppressAuthor && i.work?.let { name(it).let { f -> f.isNotBlank() && f !in said } } == true } ?: return@mapNotNull null
            if (names.any { it !in own && it in said }) n to lost.work!! else null }
    }

    private fun lead(prefix: String) = if (prefix.isBlank()) "" else prefix.trimEnd() + " "
}
