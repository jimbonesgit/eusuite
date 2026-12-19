package com.eumeter.eureferences

/**
 * LIVE CITATIONS WRITTEN IN A STYLE, wherever they are kept: a Word file's fields ([WordFile.restyled]) or a document
 * open in euoffice, whose fields the editor hands over as their codes ([EditorDesk]). One reckoning for both, so the
 * numbers, the year letters and the list come out the same whichever way a document is restyled.
 */
object LiveStyle {
    /** One citation's new text, or why it is left ([text] null). [up]: plain numbers to be raised by the host. */
    class Out(val text: String?, val up: Boolean = false, val citation: LiveCitation? = null, val why: String = "")

    /** [out] in the order the citations came; [lines] the reference list, in the style's order. */
    class Plan(val out: List<Out>, val lines: List<Styled>, val works: List<Work>)

    /** A work's one identity across the citations: its first address, else all of its data. */
    fun same(i: LiveItem): String = i.uris.firstOrNull() ?: Json.line(i.csl)

    /**
     * [live]: every live citation of the document in its order (all count for numbers and letters); [leave] says why
     * a citation is to be left as it stands (changed by hand), or null. A citation whose work the document does not
     * carry is left too.
     */
    fun plan(live: List<LiveCitation>, style: Style, numbers: NumberForm = NumberForm.SQUARE, leave: (Int) -> String? = { null }): Plan {
        val usable = live.map { c -> c.items.all { it.work != null } }
        val works = LinkedHashMap<String, Work>()
        for ((k, c) in live.withIndex()) if (usable[k]) for (i in c.items) works.putIfAbsent(same(i), i.work!!)
        // two people's copies of one work are one work
        val first = LinkedHashMap<String, Work>()
        for ((k, w) in works) first[k] = first.values.firstOrNull { it === w || (w.doi.isNotEmpty() && normalDoi(w.doi) == normalDoi(it.doi)) || (w.year == it.year && Works.same(w, it, 0.95)) } ?: w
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
