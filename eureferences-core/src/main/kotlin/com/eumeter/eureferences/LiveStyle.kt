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
    class Plan(val out: List<Out>, val lines: List<Styled>, val works: List<Work>, val rich: List<Rich> = emptyList())

    /** A work's one identity across the citations: its first address, else all of its data. */
    fun same(i: LiveItem): String = i.uris.firstOrNull() ?: Json.line(i.csl)

    /**
     * [live]: every live citation of the document in its order (all count for numbers and letters); [leave] says why
     * a citation is to be left as it stands (changed by hand), or null. A citation whose work the document does not
     * carry is left too.
     */
    fun plan(live: List<LiveCitation>, style: Hand, numbers: NumberForm? = null, notes: List<Int>? = null, leave: (Int) -> String? = { null }): Plan =
        if (style is CslHand) csl(live, style.numbered(numbers), notes, leave) else ours(live, style as Style, numbers ?: NumberForm.SQUARE, leave)

    private class Met(val usable: List<Boolean>, val first: Map<String, Work>)
    private fun met(live: List<LiveCitation>): Met {
        val usable = live.map { c -> c.items.all { it.work != null } }
        val works = LinkedHashMap<String, Work>()
        for ((k, c) in live.withIndex()) if (usable[k]) for (i in c.items) works.getOrPut(same(i)) { i.work!! }
        // two people's copies of one work are one work
        val first = LinkedHashMap<String, Work>()
        for ((k, w) in works) first[k] = first.values.firstOrNull { it === w || (w.doi.isNotEmpty() && normalDoi(w.doi) == normalDoi(it.doi)) || (w.year == it.year && Works.same(w, it, 0.95)) } ?: w
        return Met(usable, first)
    }

    /** [notes]: the footnote each citation stands in, 0 in the text; left out, what each citation says of itself. */
    private fun csl(live: List<LiveCitation>, hand: CslHand, notes: List<Int>?, leave: (Int) -> String?): Plan {
        val m = met(live); val data = HashMap<Work, Map<String, Any?>?>(); for ((k, c) in live.withIndex()) if (m.usable[k]) for (i in c.items) m.first.getValue(same(i)).let { w -> if (w !in data) data[w] = i.csl }
        val at = live.indices.filter { m.usable[it] }
        val c = hand.compose(at.map { k -> live[k].items.map { i -> CslHand.Said(m.first.getValue(same(i)), Json.text(i.json["locator"]), Json.text(i.json["label"]).ifEmpty { "page" }, i.prefix, i.suffix, i.suppressAuthor, i.authorOnly) } },
            notes = at.map { notes?.get(it) ?: live[it].note }) { data[it] }
        val out = live.mapIndexed { k, l ->
            if (!m.usable[k]) return@mapIndexed Out(null, why = "its work is not in the document")
            leave(k)?.let { return@mapIndexed Out(null, why = it) }
            val r = c.citations[at.indexOf(k)]; if (r.isEmpty) return@mapIndexed Out(null, why = "nothing to show in ${hand.label}, left as written")
            val up = CslHand.raised(r); Out(r.text, up, l.reading(r.styled(), up), rich = r)
        }
        return Plan(out, c.entries.map { it.second.styled() }, c.entries.map { it.first }, c.entries.map { it.second })
    }

    private fun ours(live: List<LiveCitation>, style: Style, numbers: NumberForm, leave: (Int) -> String?): Plan {
        val met = met(live); val usable = met.usable; val first = met.first
        val ordered = first.values.distinct()
        val number = ordered.withIndex().associate { it.value to it.index + 1 }
        val letter = HashMap<Work, String>()
        if (!style.numeric && style != Style.MLA) ordered.groupBy { Formatter.authorsInText(it, style) + "|" + it.year }.values.filter { it.size > 1 }
            .forEach { g -> g.sortedBy { Names.fold(it.title) }.forEachIndexed { i, w -> letter[w] = ('a' + i).toString() } }
        val titled = if (style != Style.MLA) emptySet() else ordered.groupBy { Formatter.authorsInText(it, style) }.values.filter { it.size > 1 }.flatten().toSet()

        val out = live.mapIndexed { k, c ->
            if (!usable[k]) return@mapIndexed Out(null, why = "its work is not in the document")
            leave(k)?.let { return@mapIndexed Out(null, why = it) }
            val ws = c.items.map { first.getValue(same(it)) }
            val plainNumbers = style.numeric && c.items.all { it.place().isEmpty() && it.prefix.isBlank() && it.suffix.isBlank() }
            // Word raises plain numbers with the run's own look; the raised signs of plain text (¹) would be raised twice
            val up = plainNumbers && numbers == NumberForm.SUPERSCRIPT
            val text = if (up) Formatter.numbers(ws.map { number.getValue(it) }).replace(" ", "") else if (plainNumbers) Formatter.numberBracket(Formatter.numbers(ws.map { number.getValue(it) }), numbers) else {
                val bits = c.items.mapIndexed { i, item ->
                    val w = ws[i]
                    val core = if (item.suppressAuthor && !style.numeric) {
                        if (style == Style.MLA) Formatter.barePages(item.place()) else (w.year?.toString() ?: "n.d.") + (letter[w] ?: w.yearSuffix) + (if (item.place().isEmpty()) "" else ", " + item.place())
                    } else Formatter.inText(w, style, number[w], item.place(), letter[w], withTitle = w in titled)
                    lead(item.prefix) + core + item.suffix.let { if (it.isBlank()) "" else if (it[0].isLetterOrDigit()) " $it" else it }
                }
                if (bits.all { it.isBlank() }) return@mapIndexed Out(null, why = "nothing to show in ${style.label}, left as written")
                Formatter.bracket(bits, style, numbers)
            }
            Out(text, up, c.reading(Styled(text), up))
        }
        val sorted = if (style.numeric) ordered else ordered.sortedBy(Formatter::sortKey)
        return Plan(out, sorted.map { Formatter.entryStyled(it, style, number[it], letter[it]) }, sorted)
    }

    private fun lead(prefix: String) = if (prefix.isBlank()) "" else prefix.trimEnd() + " "
}
