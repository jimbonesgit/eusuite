package com.eumeter.eureferences

/**
 * One proposed change to a document: replace [oldText] at [start]..[end] with [newText], because [reason]. An
 * insertion has start == end and an empty [oldText]. A proposal changes nothing until it is handed to
 * [Corrections.apply]. [italics] are the stretches of [newText] the style sets in italics (journal and book titles
 * in list entries), for a host that can write them; plain text ignores them.
 */
data class Edit(val start: Int, val end: Int, val oldText: String, val newText: String, val reason: String, val italics: List<IntRange> = emptyList()) {
    /** [newText] with its italics, as one value. */
    fun styled(): Styled = Styled(newText, italics)
}

/**
 * Works out what would put a document right against the library, and applies only what it is told to. Nothing
 * here writes to the document by itself: [propose] returns a list, the person (or the host program on their
 * behalf) picks, [apply] takes exactly those.
 */
object Corrections {
    /**
     * Proposed edits for [text] in [style]: each citation that resolves to exactly one work of the library is
     * written the way the style writes it, each entry of the reference list that is a work of the library is
     * written out from the library, and cited works the list lacks are added. A citation or entry the program is
     * not sure about is left alone and stays in the report ([Matcher.check]).
     *
     * [numberForm] is for the numeric styles: how a number is set in the text. Left out, numbers the document
     * already has stay exactly as they are written and new ones go in square brackets. Given, every numbered
     * citation the library knows is set that way: [1], (1) or ¹.
     */
    fun propose(text: String, library: ReferenceLibrary, style: Hand, numberForm: NumberForm? = null): List<Edit> {
        val form = numberForm ?: NumberForm.SQUARE
        val edits = ArrayList<Edit>()
        // a preprint whose published version the library knows is written as that version, and the reason says so
        val meant = Meant(text, library, published = true)
        val report = meant.report
        val found = meant.found
        fun libraryWork(e: RefEntry): Work? = meant.libraryWork(e)

        // a line break inside a citation or an entry is layout, not a difference
        fun flat(s: String) = s.replace(Regex("\\s+"), " ").trim()

        val cited = found.values.map { it.work }.distinct()

        // Numbers: a document already cited by number keeps its numbers; otherwise order of first mention.
        val wasNumeric = report.citations.count { it.kind == CiteKind.NUMBERED } * 2 > report.citations.size
        val numberOf = HashMap<Work, Int>()
        if (style.numeric) {
            if (wasNumeric) {
                for ((r, f) in found) r.number?.let { numberOf.getOrPut(f.work) { it } }
                // a work this document cites only by name takes its entry's number, or the next free one
                var next = maxOf(report.entries.size, report.entries.maxOfOrNull { it.label ?: 0 } ?: 0, numberOf.values.maxOrNull() ?: 0) + 1
                for (w in cited) if (w !in numberOf) numberOf[w] = report.entries.firstOrNull { libraryWork(it) == w }?.let { it.label ?: (it.index + 1) } ?: next++
            } else cited.forEachIndexed { i, w -> numberOf[w] = i + 1 }
        }

        // A CSL style writes the whole document at once: what each citation reads and each entry says, by the same numbers and letters.
        val six = style as? Style; val hand = (style as? CslHand)?.numbered(numberForm)
        val said = HashMap<Citation, List<Rich>>(); var lines: Map<Work, Rich> = emptyMap()
        if (hand != null) {
            val listedWorks = report.entries.mapNotNull { e -> libraryWork(e)?.let { it to (e.label ?: (e.index + 1)) } }
            val clusters = ArrayList<List<CslHand.Said>>(); val whose = ArrayList<Citation>()
            for (c in report.citations) { val ws = c.refs.map { found[it]?.work ?: return@map null }; if (c.partial || ws.isEmpty() || ws.any { it == null }) continue
                val l = c.refs.mapIndexed { i, r -> CslHand.Said(ws[i]!!, r.locator, prefix = r.prefix, withoutNames = c.pageOnly) }
                if (c.narrative && l.size == 1) { val s = l[0]; clusters += listOf(CslHand.Said(s.work, onlyNames = true)); clusters += listOf(CslHand.Said(s.work, s.place, withoutNames = true)); whose += c; whose += c } else { clusters += l; whose += c } }
            val made = hand.compose(clusters, listedWorks.map { it.first }.distinct(), numbers = if (style.numeric && wasNumeric) listedWorks.reversed().toMap() + numberOf else emptyMap()) { library.source(it) }
            for ((i, c) in whose.withIndex()) said[c] = (said[c] ?: emptyList()) + made.citations[i]
            lines = made.lines; if (style.numeric) for ((w, n) in made.numbers) numberOf[w] = n
        }

        // Year letters: two cited works that would read the same in the text get a and b, in title order.
        val letterOf = HashMap<Work, String>()
        if (six != null && !six.numeric) {
            cited.groupBy { Formatter.authorsInText(it, six) + "|" + it.year }.values.filter { it.size > 1 }.forEach { same ->
                same.sortedBy { Names.fold(it.title) }.forEachIndexed { i, w -> letterOf[w] = ('a' + i).toString() }
            }
        }
        fun letter(w: Work): String? = letterOf[w]
        // MLA has no year to hang a letter on: works that would read the same take a short title instead
        val titled: Set<Work> = if (six != Style.MLA) emptySet() else cited.groupBy { Formatter.authorsInText(it, six) }.values.filter { it.size > 1 }.flatten().toSet()
        // a page from an MLA citation is bare ("14"); the other styles say what the number is
        fun place(r: CiteRef): String = if (r.kind == CiteKind.AUTHOR_PAGE && six != Style.MLA) Formatter.pageWord(r.locator) else r.locator
        fun formOf(c: Citation) = if (c.superscript) NumberForm.SUPERSCRIPT else if (c.round) NumberForm.ROUND else NumberForm.SQUARE

        // ---- the citations ----
        for (c in report.citations) {
            // a citation typed in the text cannot become a footnote here
            if (c.partial || c.refs.isEmpty() || style.note) continue
            val works = c.refs.map { found[it] ?: return@map null }
            if (works.any { it == null }) continue
            // a number that stays the same number needs no rewriting, whatever its brackets look like — unless a form was asked for and this is not it
            if (style.numeric && wasNumeric && c.kind == CiteKind.NUMBERED && (numberForm == null || formOf(c) == numberForm)) continue
            val first = works[0]!!.work
            val written = if (hand != null) {
                if (c.narrative && c.refs.size != 1) continue
                val r = said[c] ?: continue; if (c.narrative) hand.narrative(first, r[0].text, r[1]) else CslHand.plain(r[0]).ifEmpty { null } ?: continue
            } else when {
                // "(14)" with the name elsewhere in the sentence: only the bracket is ours to write
                c.pageOnly -> when {
                    six == Style.MLA -> "(" + Formatter.barePages(c.refs[0].locator) + ")"
                    style.numeric -> Formatter.numberBracket(Formatter.inText(first, six!!, numberOf[first], place(c.refs[0])), form)
                    else -> "(" + ((first.year?.toString() ?: "n.d.") + (letter(first) ?: first.yearSuffix)) + ", " + place(c.refs[0]) + ")"
                }
                c.narrative && c.refs.size == 1 -> Formatter.narrative(first, six!!, numberOf[first], place(c.refs[0]), letter(first), form)
                c.narrative -> continue
                style.numeric && c.refs.all { it.locator.isBlank() && it.prefix.isBlank() } -> Formatter.numberBracket(Formatter.numbers(works.map { numberOf[it!!.work] ?: 0 }), form)
                // a number with a page or a lead-in word stands in a bracket of its own: "[5], see also [6, p. 2]"
                style.numeric -> c.refs.mapIndexed { i, r ->
                    val w = works[i]!!.work
                    (if (r.prefix.isBlank()) "" else r.prefix.trim() + " ") + Formatter.numberBracket(Formatter.inText(w, six!!, numberOf[w], place(r)), form)
                }.joinToString(", ")
                else -> Formatter.bracket(c.refs.mapIndexed { i, r ->
                    val w = works[i]!!.work
                    (if (r.prefix.isBlank()) "" else r.prefix.trim() + " ") + Formatter.inText(w, six!!, numberOf[w], place(r), letter(w), withTitle = w in titled)
                }, six!!)
            }
            val raised = written.isNotEmpty() && written[0] in "⁰¹²³⁴⁵⁶⁷⁸⁹"
            // what replaces a superscript needs a space in front; a superscript itself sits on the word before it, so the gap goes
            val new = if (c.superscript && !raised) " $written" else written
            var start = c.start
            if (raised && !c.superscript) while (start > 0 && (text[start - 1] == ' ' || text[start - 1] == '\t')) start--
            val old = text.substring(start, c.end)
            if (flat(new) == flat(old)) continue
            val notes = works.mapNotNull { it!!.note.ifEmpty { null } }
            val why = when {
                notes.isNotEmpty() -> notes.joinToString("; ")
                c.kind == CiteKind.KEY -> "key resolved to " + works.joinToString("; ") { it!!.work.label() }
                else -> "written in ${style.label} style"
            }
            edits += Edit(start, c.end, old, new, why)
        }

        // ---- the list ----
        fun write(w: Work, number: Int? = numberOf[w]): Styled = if (six != null) Formatter.entryStyled(w, six, number, letter(w)) else lines[w]?.styled() ?: Styled("")
        if (hand != null && !hand.listed) return edits
        fun edit(start: Int, end: Int, old: String, new: Styled, why: String) = Edit(start, end, old, new.text, why, new.italics)
        val section = report.section
        if (section == null || report.entries.isEmpty()) {
            if (cited.isNotEmpty() && section == null) {
                val ordered = if (style.numeric) cited.sortedBy { numberOf[it] ?: Int.MAX_VALUE } else cited.sortedBy(Formatter::sortKey)
                val lead = if (text.endsWith("\n\n")) "" else if (text.endsWith("\n")) "\n" else "\n\n"
                val heading = if (six == Style.MLA || style.id == "modern-language-association") "Works Cited" else if (style.note) "Bibliography" else "References"
                if (ordered.isNotEmpty()) edits += edit(text.length, text.length, "", Styled("$lead$heading\n\n") + Styled.join(ordered.map { write(it) }, "\n") + "\n", "reference list added: ${cited.size} cited work${if (cited.size == 1) "" else "s"}")
            }
            return edits
        }
        val entries = report.entries
        // new entries are set apart the way the list already sets its entries apart (a line, or a blank line)
        val gap = if (entries.size >= 2) text.substring(entries[0].end, entries[1].start).filter { it == '\n' }.ifEmpty { "\n" } else "\n"
        val listed = entries.mapNotNull { libraryWork(it) }.toSet()
        val absent = cited.filter { it !in listed }

        if (style.numeric != wasNumeric) {
            // The order of the whole list changes with the kind of style (by number, or by name), so the list is
            // proposed as one piece. Entries the library does not know are kept word for word.
            class Row(val key: String, val number: Int, val line: Styled)
            val rows = ArrayList<Row>()
            val done = HashSet<Work>()
            val strip = Regex("""^\s*(?:\[\d{1,3}\]|\(?\d{1,3}[.)])\s+""")
            for (e in entries) {
                val w = libraryWork(e)
                val own = text.substring(e.start, e.end)
                when {
                    w == null -> rows += Row(Formatter.sortKey(e.work), Int.MAX_VALUE, Styled(if (style.numeric) own else strip.replace(own, "")))
                    !done.add(w) -> {}
                    style.numeric && numberOf[w] == null -> rows += Row(Formatter.sortKey(w), Int.MAX_VALUE, if (six != null) Formatter.entryStyled(w, six, null, null) else write(w))
                    else -> rows += Row(Formatter.sortKey(w), numberOf[w] ?: 0, write(w))
                }
            }
            for (w in absent) rows += Row(Formatter.sortKey(w), numberOf[w] ?: 0, write(w))
            val ordered = if (style.numeric) rows.sortedBy { it.number } else rows.sortedBy { it.key }
            val start = entries.first().start; val end = entries.last().end
            val new = Styled.join(ordered.map { it.line }, gap)
            val kept = rows.count { it.number == Int.MAX_VALUE }
            if (new.text != text.substring(start, end)) {
                edits += edit(start, end, text.substring(start, end), new, "list written in ${style.label} style, " + (if (style.numeric) "in order of first citation" else "in order of names") +
                    (if (absent.isNotEmpty()) "; ${absent.size} cited work${if (absent.size == 1) "" else "s"} added" else "") +
                    (if (style.numeric && kept > 0) "; $kept entr${if (kept == 1) "y" else "ies"} not cited or not in the library kept at the end unnumbered" else ""))
            }
            return edits
        }

        // Same kind of style as the document: each entry in its place.
        // A preprint listed beside its own published version is the same work twice: its entry goes (a numbered list keeps it, its numbers are cited).
        val own = entries.filter { meant.became(it) == null }.mapNotNull { libraryWork(it) }.toSet()
        for (e in entries) {
            val w = libraryWork(e) ?: continue
            val became = meant.became(e)
            if (became != null && w in own) {
                if (style.numeric) continue
                val next = entries.getOrNull(e.index + 1)?.takeIf { it.start >= e.end }; val before = entries.getOrNull(e.index - 1)
                val (from, to) = if (next != null) e.start to next.start else if (before != null) before.end to e.end else e.start to e.end
                edits += Edit(from, to, text.substring(from, to), "", "the same work twice in the list: $became, which is listed too. This entry can go")
                continue
            }
            val number = if (style.numeric) (e.label ?: (e.index + 1)) else null
            val new = if (six != null) Formatter.entryStyled(w, six, number, letter(w)) else write(w)
            val old = text.substring(e.start, e.end)
            if (flat(new.text) == flat(old)) continue
            val diffs = Compare.differences(e.work.copy(doi = e.work.doi), w).filter { it.field in setOf("year", "authors", "doi") || (it.field == "title" && Names.titleSimilarity(it.old, it.new) < 0.8) }
            val why = became ?: if (diffs.isEmpty()) "entry written in ${style.label} style" else diffs.joinToString("; ") { d -> if (d.old.isEmpty() || d.field == "authors") d.reason else "${d.reason}: ${d.old} → ${d.new}" }
            edits += edit(e.start, e.end, old, new, why)
        }
        for (w in absent) {
            val reason = "entry added: ${w.label()} is cited but not in the list"
            if (style.numeric) {
                val at = entries.last().end
                edits += edit(at, at, "", Styled(gap) + write(w), reason)
            } else {
                // put where the alphabet puts it
                val key = Formatter.sortKey(w)
                val next = entries.firstOrNull { Formatter.sortKey(libraryWork(it) ?: it.work) > key }
                if (next != null) edits += edit(next.start, next.start, "", write(w) + gap, reason)
                else edits += edit(entries.last().end, entries.last().end, "", Styled(gap) + write(w), reason)
            }
        }
        return edits.sortedBy { it.start }
    }

    /**
     * [text] with exactly the edits passed in applied, and nothing else. Refuses (IllegalArgumentException) an
     * edit whose [Edit.oldText] is no longer what the document holds there, and edits that overlap: a proposal
     * made for another state of the document must never land on this one.
     */
    fun apply(text: String, edits: List<Edit>): String {
        // an insertion in front of a replaced stretch goes first, so the two do not count as overlapping
        val ordered = edits.withIndex().sortedWith(compareBy({ it.value.start }, { it.value.end }, { it.index })).map { it.value }
        var last = 0
        for (e in ordered) {
            require(e.start in 0..e.end && e.end <= text.length) { "edit outside the document: ${e.start}..${e.end}" }
            require(text.substring(e.start, e.end) == e.oldText) { "the document no longer reads \"${e.oldText}\" at ${e.start}" }
            require(e.start >= last) { "edits overlap at ${e.start}" }
            last = e.end
        }
        val sb = StringBuilder(text.length + ordered.sumOf { it.newText.length })
        var at = 0
        for (e in ordered) { sb.append(text, at, e.start).append(e.newText); at = e.end }
        return sb.append(text, at, text.length).toString()
    }
}

/** What the citations and the entries of [text] mean in [library]: the half of [Corrections.propose] that only looks. */
internal class Meant(text: String, private val library: ReferenceLibrary, /** A preprint is read as its published version where the library knows one ([ReferenceLibrary.published]). */ private val published: Boolean = false) {
    val report: DocumentReport = Matcher.check(text, library)
    private val resolver = Resolver(library)

    // each entry of the list as a work of the library, when exactly one is the same work
    private val entryWork = HashMap<Int, Work?>()
    private fun entryItself(e: RefEntry): Work? = entryWork.getOrPut(e.index) {
        (if (e.work.doi.isNotEmpty()) library.byDoi(e.work.doi) else null) ?: library.works().filter { Works.same(e.work, it) }.singleOrNull()
    }
    private fun becomes(w: Work?): Published? = if (published && w != null) library.published(w) else null
    fun libraryWork(e: RefEntry): Work? = entryItself(e).let { becomes(it)?.work ?: it }
    /** Why [e], a preprint's entry, is read as its published version; null for every other entry. */
    fun became(e: RefEntry): String? = becomes(entryItself(e))?.why

    // what the citation had wrong against the work it means: said in the reason, so that a changed year is never a surprise
    private fun slip(ref: CiteRef, w: Work): String {
        if (ref.kind != CiteKind.AUTHOR_DATE) return ""
        val said = ArrayList<String>()
        if (ref.year != null && w.year != null && ref.year != w.year) said += "year ${ref.year} put right to ${w.year}"
        for ((i, cited) in ref.authors.withIndex()) {
            val listed = w.authors.getOrNull(i)?.family ?: break
            if (!Names.sameFamily(cited, listed) && Names.nearFamily(cited, listed)) said += "name $cited put right to $listed"
        }
        return said.joinToString("; ")
    }

    // each reference in the text as a work of the library, with what had to be put right to get there
    class Found(val work: Work, val note: String)
    private val troubled = report.issues.mapNotNull { it.ref }.toSet()
    private fun find(ref: CiteRef): Found? = found(ref)?.let { f -> becomes(f.work)?.let { p -> Found(p.work, listOf(f.note, p.why).filter { it.isNotEmpty() }.joinToString("; ")) } ?: f }
    private fun found(ref: CiteRef): Found? {
        val direct = if (ref.kind == CiteKind.NUMBERED) Resolution.None else resolver.resolve(ref)
        val entry = report.entryOf(ref)
        val viaEntry = entry?.let(::entryItself)
        // The document's own list says what was meant, unless the citation only fitted its entry loosely and
        // fits another work of the library exactly ("Smith 2018" beside a listed Smith 2019, with both in the library).
        if (viaEntry != null && !(ref in troubled && direct is Resolution.One && direct.exact && direct.work != viaEntry)) return Found(viaEntry, slip(ref, viaEntry))
        return if (direct is Resolution.One) Found(direct.work, slip(ref, direct.work)) else null
    }

    /** Every reference of the text that comes to exactly one work of the library. */
    val found: Map<CiteRef, Found> = LinkedHashMap<CiteRef, Found>().also { for (c in report.citations) for (r in c.refs) find(r)?.let { f -> it[r] = f } }
}
