package com.eumeter.eureferences

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** What was done to a document, and what was left alone and why, in words that can be shown as they are. */
class WordChange(val file: WordFile, val done: List<String>, val left: List<String>)

/**
 * A Word document (.docx) with its citations: read, made live, or rewritten in another style, in the fields Zotero
 * itself uses ([LiveField]), so that Word with Zotero on Windows and Mac, LibreOffice and euoffice all work with them.
 *
 * The document's XML is never parsed and written out again: changes are cut into the text of the one part they
 * concern, and every other byte of every part stays as it came. A [WordFile] is not changed; each change gives another.
 */
class WordFile private constructor(private val parts: List<Pair<String, ByteArray>>) {
    /** A citation in the document. [live] is null for a field that cannot be read, or another manager's. */
    class Cited internal constructor(val kind: LiveField.Kind, val live: LiveCitation?, val shown: String, internal val field: Field, internal val part: Part) {
        /** A person rewrote the text by hand after the program wrote it. */
        val changedByHand: Boolean get() = live != null && live.plain.isNotEmpty() && live.plain != shown
    }

    internal class Field(val codeFrom: Int, val start: Int) {
        val code = StringBuilder()
        /** Where each piece of the code stands in the XML, so that it can be replaced. */
        val codePieces = ArrayList<IntRange>()
        /** Just after the "separate" run, and just before the "end" run; -1 until seen. */
        var resultFrom = -1; var resultTo = -1
        var textFrom = -1; var textTo = -1
        var simple = false
        var runProperties = ""
        var paragraphProperties = ""
        var depth = 0
        var resultDepth = -1
        var done = false
    }

    /** A stretch of text in one <w:t>. */
    internal class Piece(val from: Int, val length: Int, val xmlFrom: Int, val xmlTo: Int, val tagFrom: Int, val runProperties: String, val inField: Boolean, val paragraph: Int, val lone: Boolean)

    internal class Para(val index: Int, val from: Int, var to: Int = -1, var bodyFrom: Int = -1, var closeAt: Int = -1)

    internal class Part(val name: String, val xml: String) {
        /** The prefix of Word's own names, "w" in every file Word writes. */
        val w: String = Regex("""xmlns:(\w+)="http://(?:schemas\.openxmlformats\.org/wordprocessingml/2006/main|purl\.oclc\.org/ooxml/wordprocessingml/main)"""").find(xml)?.groupValues?.get(1) ?: "w"
        val text = StringBuilder()
        val pieces = ArrayList<Piece>()
        val fields = ArrayList<Field>()
        val paragraphs = ArrayList<Para>()
        init { read() }

        private fun attribute(tag: String, name: String): String? = Regex("""\s$w:$name\s*=\s*(?:"([^"]*)"|'([^']*)')""").find(tag)?.let { m -> Xml.plain(m.groupValues[1].ifEmpty { m.groupValues[2] }) }

        private fun read() {
            val open = ArrayList<Field>()
            val paras = ArrayList<Para>()
            val pPr = ArrayList<String>()
            var rPr = ""
            var runFrom = -1
            var runTexts = 0
            var skip = 0          // inside mc:Fallback: the same text a second time, for old programs
            var tFrom = -1; var tTag = -1; var tLone = false
            var iFrom = -1
            fun inCode() = open.any { it.resultFrom < 0 }
            fun put(s: String) { if (!inCode()) text.append(s) }
            for (t in Xml.tags(xml)) {
                val name = t.name
                // (and what a tracked move took away: it stands again where it went)
                if ((name == "mc:Fallback" || name == "$w:moveFrom") && !t.alone) { skip += if (t.close) -1 else 1; continue }
                if (skip > 0) continue
                if (!name.startsWith("$w:")) continue
                when (name.substring(w.length + 1)) {
                    "p" -> when {
                        t.alone -> put("\n")
                        t.close -> { if (paras.isNotEmpty()) { val p = paras.removeAt(paras.size - 1); p.to = text.length; p.closeAt = t.from; pPr.removeAt(pPr.size - 1) }; put("\n") }
                        else -> { val p = Para(paragraphs.size, text.length, bodyFrom = t.to); paragraphs += p; paras += p; pPr += "" }
                    }
                    // (the change a tracked edit records is a pPr inside a pPr: the outer one is the paragraph's)
                    "pPr" -> if (t.alone) { paras.lastOrNull()?.let { p -> if (pPr.last().isEmpty() && xml.substring(p.bodyFrom, t.from).isBlank()) p.bodyFrom = t.to } } else if (t.close && paras.isNotEmpty() && pPr.last().isEmpty()) { val p = paras.last(); val from = xml.indexOf("<$w:pPr", p.bodyFrom); if (from in 0 until t.from) { val end = Xml.closing(xml, from, "$w:pPr"); pPr[pPr.size - 1] = xml.substring(from, end); p.bodyFrom = end } }
                    "r" -> if (t.close) { runFrom = -1; rPr = "" } else if (!t.alone) { runFrom = t.from; rPr = ""; runTexts = 0
                        val after = t.to
                        if (xml.startsWith("<$w:rPr>", after) || xml.startsWith("<$w:rPr ", after)) rPr = xml.substring(after, Xml.closing(xml, after, "$w:rPr")) }
                    "t" -> if (t.close) {
                        if (tFrom >= 0) {
                            val s = Xml.plain(xml.substring(tFrom, t.from))
                            if (!inCode() && s.isNotEmpty()) { pieces += Piece(text.length, s.length, tFrom, t.from, tTag, rPr, open.isNotEmpty(), paras.lastOrNull()?.index ?: -1, tLone); text.append(s) }
                            tFrom = -1
                        }
                    } else if (!t.alone) { tFrom = t.to; tTag = t.from; tLone = runFrom >= 0; runTexts++ }
                    "tab" -> if (runFrom >= 0) put("\t")
                    "br", "cr" -> if (runFrom >= 0) put("\n")
                    "noBreakHyphen" -> put("-")
                    "instrText" -> if (t.close) { if (iFrom >= 0) open.lastOrNull { it.resultFrom < 0 }?.let { f -> f.code.append(Xml.plain(xml.substring(iFrom, t.from))); f.codePieces += iFrom until t.from }; iFrom = -1 } else if (!t.alone) iFrom = t.to
                    "fldChar" -> {
                        if (t.close) continue
                        when (attribute(t.text(xml), "fldCharType")) {
                            "begin" -> open += Field(runFrom, text.length).also { it.depth = open.size }
                            "separate" -> open.lastOrNull()?.let { f -> f.resultFrom = Xml.closing(xml, runFrom, "$w:r"); f.textFrom = text.length; f.resultDepth = paras.size; f.paragraphProperties = pPr.lastOrNull() ?: "" }
                            "end" -> if (open.isNotEmpty()) { val f = open.removeAt(open.size - 1); f.resultTo = runFrom; f.textTo = text.length; f.done = f.resultFrom >= 0; if (f.textFrom < 0) { f.textFrom = text.length }; fields += f }
                        }
                    }
                    "fldSimple" -> if (t.close) { if (open.isNotEmpty() && open.last().simple) { val f = open.removeAt(open.size - 1); f.resultTo = t.from; f.textTo = text.length; f.done = true; fields += f } }
                        else if (!t.alone) open += Field(t.from, text.length).also { f -> f.simple = true; f.code.append(attribute(t.text(xml), "instr") ?: ""); f.resultFrom = t.to; f.textFrom = text.length }
                }
            }
            for (f in fields) f.runProperties = pieces.firstOrNull { it.xmlFrom in f.resultFrom..maxOf(f.resultFrom, f.resultTo) }?.runProperties ?: ""
            fields.sortBy { it.start }
        }

        /**
         * What has to survive when the text a field shows is written anew: the marks of bookmarks and comments in it.
         * Null when there is more to it than runs of text (a tracked change, a table, text in the field's own runs), and
         * then it is not rewritten. [paragraphs]: whole paragraphs may be in it, as in a list of works.
         */
        fun rewritable(f: Field, paragraphs: Boolean): String? {
            if (f.simple || f.resultFrom > f.resultTo) return null
            if (pieces.any { it.from >= f.textFrom && it.from + it.length <= f.textTo && it.xmlFrom !in f.resultFrom..f.resultTo }) return null
            val region = xml.substring(f.resultFrom, f.resultTo)
            val kept = StringBuilder()
            var inside = ""; var balance = 0
            for (t in Xml.tags(region)) {
                if (inside.isNotEmpty()) { if (t.close && t.name == inside) inside = ""; continue }
                when (t.name) {
                    "$w:r", "$w:pPr" -> if (t.name == "$w:pPr" && !paragraphs) return null else if (t.close) return null else if (!t.alone) inside = t.name
                    "$w:p" -> { if (!paragraphs) return null; if (t.close) balance-- else if (!t.alone) balance++ }
                    "$w:proofErr" -> {}
                    "$w:bookmarkStart", "$w:bookmarkEnd", "$w:commentRangeStart", "$w:commentRangeEnd" -> if (t.alone) kept.append(t.text(region)) else return null
                    else -> return null
                }
            }
            if (inside.isNotEmpty() || balance != 0 || region.contains("<$w:sectPr") || f.paragraphProperties.contains("<$w:sectPr") || region.contains("<$w:footnoteReference") || region.contains("<$w:drawing")) return null
            return kept.toString()
        }

        fun shown(f: Field): String = if (f.textFrom in 0..f.textTo) text.substring(f.textFrom, f.textTo) else ""
    }

    private fun part(name: String): String? = parts.firstOrNull { it.first == name }?.second?.toString(Charsets.UTF_8)?.removePrefix("﻿")
    private val mainName: String = run {
        // the main part is named in the package's relations; Word writes word/document.xml, some programs another name
        val rels = part("_rels/.rels") ?: ""
        val tag = Regex("""<Relationship\b[^>]*/officeDocument"[^>]*>""").find(rels)?.value ?: ""
        Regex("""Target="/?([^"]+)"""").find(tag)?.groupValues?.get(1)?.takeIf { n -> parts.any { it.first == n } } ?: "word/document.xml"
    }
    internal val body: Part = Part(mainName, part(mainName) ?: throw NotWord("this is not a Word document (.docx): it has no $mainName"))
    internal val notes: List<Part> = listOf("footnotes.xml", "endnotes.xml").mapNotNull { n -> val name = mainName.substringBeforeLast('/', "").let { if (it.isEmpty()) n else "$it/$n" }; part(name)?.let { Part(name, it) } }

    /** The document's text, a paragraph a line, with citations as they read. Notes are not in it. */
    val text: String get() = body.text.toString()

    /** Every field of a reference manager, in order: the body's, then the notes'. */
    val citations: List<Cited> = (listOf(body) + notes).flatMap { p ->
        p.fields.filter { it.done }.mapNotNull { f -> LiveField.kind(f.code.toString())?.takeIf { it != LiveField.Kind.BIBLIOGRAPHY }?.let { k -> Cited(k, LiveField.citation(f.code.toString()), p.shown(f), f, p) } }
    }
    private val lists: List<Field> get() = body.fields.filter { it.done && LiveField.kind(it.code.toString()) == LiveField.Kind.BIBLIOGRAPHY }
    /** The list of works is a live one. */
    val hasLiveList: Boolean get() = lists.isNotEmpty()

    private val customName = "docProps/custom.xml"
    val preferences: LivePreferences? = part(customName)?.let { c ->
        val sb = StringBuilder()
        var i = 1
        // Zotero cuts its settings into properties of at most 255 characters and reads them back from 1 until one is missing
        while (true) { val v = Regex("""<property\b[^>]*\bname="ZOTERO_PREF_$i"[^>]*>\s*<[\w:]+>([^<]*)</""").find(c)?.groupValues?.get(1) ?: break; sb.append(Xml.plain(v)); i++ }
        if (sb.startsWith("<")) LivePreferences(sb.toString()) else null
    }

    /**
     * The works the document itself carries, as a library: what lets someone work on a manuscript whose authors'
     * libraries they do not have. Each work once, by its address.
     */
    fun library(): ListLibrary = ListLibrary.ofCsl(citations.mapNotNull { it.live }.flatMap { it.items }.filter { it.csl != null }.distinctBy { it.uris.firstOrNull() ?: Json.line(it.csl) }
        .map { i -> i.csl!!.toMutableMap().also { c -> i.uris.firstOrNull { ZoteroAddress.key(it) != null }?.let { c["id"] = it } } })

    /**
     * Citations typed as plain text made live: each that comes to exactly one work of [library] is put into a field,
     * READING AS IT DID (a `@key` is written out in [style]); a reference list whose every entry is cited becomes the
     * live list. What is not sure is left alone and named. From then on Zotero, or [restyled], can rewrite them all.
     */
    fun linked(library: ReferenceLibrary, style: Hand): WordChange {
        val done = ArrayList<String>(); val left = ArrayList<String>()
        if (preferences?.bookmarks == true) return WordChange(this, done, listOf("This document keeps its citations as bookmarks. In Zotero's Document Preferences choose Fields first; nothing was changed."))
        val meant = Meant(text, library)
        val cuts = ArrayList<Xml.Cut>()
        val section = meant.report.section
        val spans = ArrayList<Span>()
        var count = 0
        val cited = LinkedHashSet<Work>()
        for (c in meant.report.citations) {
            if (c.refs.isEmpty()) continue
            if (section != null && c.start >= section.headingStart && c.start < section.end) continue
            if (body.pieces.any { it.inField && it.from < c.end && it.from + it.length > c.start }) continue
            fun no(why: String) { left += "\"${c.text.replace('\n', ' ').trim()}\": $why" }
            val found = c.refs.map { meant.found[it] }
            if (c.partial) { no("part of it is not read as a reference"); continue }
            if (found.any { it == null }) { no("not exactly one work of the library"); continue }
            if (found.any { it!!.note.isNotEmpty() }) { no(found.first { it!!.note.isNotEmpty() }!!.note + "; put it right first"); continue }
            if (c.pageOnly) { no("only a page: the name is elsewhere in the sentence"); continue }
            // "Smith (2019)": the name is the sentence's own word and stays outside; the field is the bracket, without the name
            var start = c.start
            if (c.narrative) {
                if (c.refs.size != 1) { no("several works behind one name in the sentence"); continue }
                val at = text.indexOfAny(charArrayOf('(', '[', '（', '［'), c.start)
                if (at < 0 || at >= c.end) { no("no bracket to make live"); continue }
                start = at
            }
            while (start < c.end && text[start].isWhitespace()) start++
            val works = found.map { it!!.work }
            val shown = if (c.kind == CiteKind.KEY) (if (style is CslHand) style.compose(listOf(c.refs.mapIndexed { i, r -> CslHand.Said(works[i], r.locator, prefix = r.prefix) })) { library.source(it) }.citations[0].text else Formatter.bracket(c.refs.mapIndexed { i, r -> lead(r.prefix) + Formatter.inText(works[i], style as Style, null, r.locator) }, style as Style)) else text.substring(start, c.end)
            if (c.kind == CiteKind.KEY && style.numeric) { no("a key needs a number, which the list gives: restyle after making the others live"); continue }
            if (c.kind == CiteKind.KEY && style.note) { no("${style.label} cites in footnotes: make it live in a style for the text, then change the style"); continue }
            val items = c.refs.mapIndexed { i, r -> LiveItem.of(works[i], library, r.prefix, if (r.kind == CiteKind.AUTHOR_PAGE) Formatter.pageWord(r.locator) else r.locator, suppressAuthor = c.narrative && c.kind != CiteKind.NUMBERED) }
            val span = Span(start, c.end, LiveField.code(LiveCitation.of(items, Styled(shown))), shown.takeIf { c.kind == CiteKind.KEY })
            if (!holds(span)) { no("it runs over the edge of a paragraph, a link or a tracked change"); continue }
            spans += span; cited += works; count++
        }
        if (count > 0) done += "$count citation${if (count == 1) "" else "s"} made live"
        val known = citations.mapNotNull { it.live }.flatMap { it.items }.mapNotNull { it.work }
        if (section != null && meant.report.entries.isNotEmpty() && !hasLiveList && (count > 0 || citations.isNotEmpty())) {
            // Zotero writes the list anew from what is cited: an entry nobody cites would vanish, so then the list stays plain
            val orphans = meant.report.entries.filter { e -> meant.libraryWork(e).let { w -> (w == null || w !in cited) && known.none { Works.surely(e.work, it) } } }
            val first = meant.report.entries.first(); val last = meant.report.entries.last()
            if (orphans.isNotEmpty()) left += "The reference list stays plain text: a live list holds only what is cited, and ${orphans.size} of its ${meant.report.entries.size.let { if (it == 1) "1 entry" else "$it entries" }} ${if (orphans.size == 1) "is" else "are"} not tied to a live citation (${orphans.take(3).joinToString("; ") { it.work.label() }}${if (orphans.size > 3) "; …" else ""})"
            else {
                val a = body.paragraphs.firstOrNull { it.to >= first.start && it.from <= first.start }; val b = body.paragraphs.lastOrNull { it.from <= last.start && it.to >= last.start }
                if (a != null && b != null && body.fields.none { it.start in a.from..b.to }) {
                    cuts += Xml.Cut(a.bodyFrom, a.bodyFrom, begin("", LiveField.bibliographyCode())); cuts += Xml.Cut(b.closeAt, b.closeAt, end("")); done += "the reference list made live (${meant.report.entries.size.let { if (it == 1) "1 entry" else "$it entries" }})"
                }
            }
        } else if (section == null && count > 0) left += "There is no reference list: in Word, Zotero's Add/Edit Bibliography puts one where the cursor is"
        cuts += fieldsAt(spans)
        if (cuts.isEmpty()) return change(this, done, left)
        var out = with(body.name, Xml.cut(body.xml, cuts))
        if (preferences == null) out = out.withPreferences(LivePreferences.of(style))
        return change(out, done, left)
    }

    /** Which citations read as another work before they were written again ([LiveStyle.misread]), each with what it says now. */
    private fun misread(live: List<LiveCitation>, now: (Int) -> String?): List<String> = LiveStyle.misread(live).mapNotNull { (n, w) -> now(n)?.let { "\"${live[n].plain}\" named another work than the one it cites, ${w.label()}; it says \"$it\" now" } }

    /**
     * Every live citation and the live list written anew in [style]. A citation a person changed by hand is left
     * as they wrote it, as Zotero leaves it. A CSL style may cite in footnotes: then what stood in the text goes into
     * footnotes of its own, and back again when a style for the text is chosen ([Notes]).
     */
    fun restyled(style: Hand, numbers: NumberForm? = null, /** The person's own, which knows what they made one ([LiveStyle]). */ library: ReferenceLibrary? = null, /** The person said to write the list though lines of it were changed by hand. */ listOver: Boolean = false): WordChange {
        if (style is CslHand) return Restyle(style.numbered(numbers), library, listOver).go()
        style as Style
        val done = ArrayList<String>(); val left = ArrayList<String>()
        if (preferences?.bookmarks == true) return WordChange(this, done, listOf("This document keeps its citations as bookmarks. In Zotero's Document Preferences choose Fields first; nothing was changed."))
        val all = citations.filter { it.part === body }
        val live = all.filter { it.live != null && it.live.items.all { i -> i.work != null } }
        (all - live.toSet()).forEach { left += "\"${it.shown}\": " + if (it.kind == LiveField.Kind.OTHER) "another program's field, not read here" else "its work is not in the document" }
        if (citations.size > all.size) left += "${citations.size - all.size} citation(s) in notes left as they are"
        if (live.isEmpty()) return WordChange(this, done, left)
        val plan = LiveStyle.plan(live.map { it.live!! }, style, numbers, library = library) { i -> if (live[i].changedByHand || live[i].live!!.keep) "changed by hand, left as written" else null }
        val cuts = ArrayList<Xml.Cut>()
        var count = 0
        for ((i, c) in live.withIndex()) {
            val o = plan.out[i]
            if (o.text == null) { left += "\"${c.shown}\": ${o.why}"; continue }
            val text = o.text; val up = o.up
            val code = LiveField.recode(c.field.code.toString(), o.citation!!)
            if (text == c.shown && code == c.field.code.toString()) continue
            val kept = body.rewritable(c.field, paragraphs = false)
            if (kept == null || c.field.codePieces.isEmpty()) { left += "\"${c.shown}\": its field is built in a way not rewritten here"; continue }
            c.field.codePieces.forEachIndexed { k, r -> cuts += Xml.Cut(r.first, r.last + 1, if (k == 0) Xml.escaped(code) else "") }
            cuts += Xml.Cut(c.field.resultFrom, c.field.resultTo, run(raised(c.field.runProperties, up), Styled(text)) + kept)
            count++
        }
        if (count > 0) done += "$count citation${if (count == 1) "" else "s"} written in ${style.label} style"
        done += misread(live.map { it.live!! }) { plan.out[it].text }
        if (count > 0) done += plan.said
        for (f in lists.take(1)) {
            val json = Regex("""\{.*\}""", RegexOption.DOT_MATCHES_ALL).find(f.code.toString())?.value?.let { try { Json.obj(Json.parse(it)) } catch (e: Json.Bad) { null } }
            val touched = listOf("uncited", "omitted", "custom").any { k -> (json?.get(k) as? Collection<*>)?.isNotEmpty() == true || (json?.get(k) as? Map<*, *>)?.isNotEmpty() == true }
            val w = body.w
            val kept = body.rewritable(f, paragraphs = true)
            if (touched) left += "The list has works added, left out or rewritten by hand: left as it is (Zotero can refresh it)"
            else if (left.any { it.endsWith("its work is not in the document") }) left += "The list is left as it is: a citation's work is not in the document, and would be missing from it"
            else if (kept == null) left += "The list is built in a way not rewritten here: left as it is (Zotero can refresh it)"
            else if (!listOver && typedInList(f).isNotEmpty()) left += listLeft(typedInList(f))
            else {
                val lines = plan.lines
                marked(f, lines.map { it.text })?.let { cuts += it }
                cuts += Xml.Cut(f.resultFrom, f.resultTo, lines.joinToString("</$w:p><$w:p>${f.paragraphProperties}") { run(f.runProperties, it) } + kept)
                done += "the reference list written in ${style.label} style (${lines.size} works)"
            }
        }
        if (cuts.isEmpty()) return change(this, done, left)
        val out = with(body.name, Xml.cut(body.xml, cuts)).withPreferences(preferences?.withStyle(style) ?: LivePreferences.of(style))
        return change(out, done, left)
    }

    /** The lines of the live list a person typed or changed since it was written here ([LiveField.listByHand]). */
    private fun typedInList(f: Field): List<String> = LiveField.listByHand(f.code.toString(), body.shown(f))
    private fun listLeft(typed: List<String>) = "The list has ${if (typed.size == 1) "a line" else "${typed.size} lines"} changed by hand since it was written (\"${typed[0].take(70)}${if (typed[0].length > 70) "…" else ""}\"${if (typed.size > 1) " and ${typed.size - 1} more" else ""}): left as it is. Writing the list again takes ${if (typed.size == 1) "that change" else "those changes"} away, so it is done only when you say so."
    /** The cuts that make the list's field say what it is written as now; null where its code is built in a way not rewritten here (the list is written all the same). */
    private fun marked(f: Field, lines: List<String>): List<Xml.Cut>? = f.codePieces.takeIf { it.isNotEmpty() }?.let { p -> val code = LiveField.listCode(f.code.toString(), lines); p.mapIndexed { k, r -> Xml.Cut(r.first, r.last + 1, if (k == 0) Xml.escaped(code) else "") } }

    /**
     * Every live citation of a preprint whose published version [library] knows, pointed at that version and written
     * anew in [style] with the rest; the live list follows. Its page and the words around it stay. A citation changed by
     * hand is left. The fields stay Zotero's own ([PublishedCites]); where the published work is not in Zotero, [left]
     * says so. Like every change, this gives a new document and never writes over the file.
     */
    fun published(library: ReferenceLibrary, style: Hand, numbers: NumberForm? = null): WordChange {
        if (preferences?.bookmarks == true) return WordChange(this, emptyList(), listOf("This document keeps its citations as bookmarks. In Zotero's Document Preferences choose Fields first; nothing was changed."))
        val index = PublishedCites(library); val left = ArrayList<String>(); val swaps = ArrayList<PublishedCites.Swap>()
        val cuts = LinkedHashMap<Part, ArrayList<Xml.Cut>>(); var count = 0
        if (index.any) for (c in citations) {
            val live = c.live ?: continue; val (now, s) = index.of(live) ?: continue
            if (c.changedByHand || live.keep) { left += "\"${c.shown}\": cites a preprint that has been published, but was changed by hand: left as written"; continue }
            if (c.field.codePieces.isEmpty()) { left += "\"${c.shown}\": its field is built in a way not rewritten here"; continue }
            val code = LiveField.recode(c.field.code.toString(), now)
            c.field.codePieces.forEachIndexed { k, r -> cuts.getOrPut(c.part) { ArrayList() } += Xml.Cut(r.first, r.last + 1, if (k == 0) Xml.escaped(code) else "") }
            swaps += s; count++
        }
        if (count == 0) return WordChange(this, emptyList(), left.ifEmpty { listOf("No live citation here is of a preprint whose published version is in your library.") })
        var out = this; for ((p, l) in cuts) out = out.with(p.name, Xml.cut(p.xml, l))
        val written = out.restyled(style, numbers, library)
        val works = swaps.distinctBy { it.from }
        val done = arrayListOf("$count citation${if (count == 1) "" else "s"} of ${works.size} preprint${if (works.size == 1) "" else "s"} now cite${if (count == 1) "s" else ""} the published version: " + works.joinToString("; ") { "${it.to.label()} (${it.why})" })
        works.filter { !it.inZotero }.takeIf { it.isNotEmpty() }?.let { l -> left += "Not in Zotero: " + l.joinToString("; ") { it.to.label() } + ". The document carries ${if (l.size == 1) "this work" else "these works"} itself, so Zotero and Word still write the citation; to have Zotero link it to its library, add ${if (l.size == 1) "it" else "them"} in Zotero." }
        return WordChange(written.file, done + written.done, left + written.left)
    }

    /**
     * The same document with its fields' codes as Word's Zotero looks for them, a space at each end. LibreOffice, and
     * what is built on it, drops those spaces when it saves a .docx (seen 2026-12-15), and Zotero's Word plugins search
     * for " ADDIN ZOTERO_" with the space in front. The number is how many fields needed it. Notes are mended too.
     */
    fun mended(): Pair<WordFile, Int> {
        var out = this; var n = 0
        for (p in listOf(body) + notes) {
            val cuts = ArrayList<Xml.Cut>()
            for (f in p.fields) {
                val k = LiveField.kind(f.code.toString())
                if (!f.done || f.simple || f.codePieces.isEmpty() || k == null || k == LiveField.Kind.OTHER || f.code.startsWith(" ") && f.code.endsWith(" ")) continue
                for (piece in listOf(f.codePieces.first(), f.codePieces.last()).distinct()) {
                    val tag = p.xml.lastIndexOf('<', piece.first - 1)
                    if (!p.xml.substring(tag, piece.first).contains("xml:space")) cuts += Xml.Cut(piece.first - 1, piece.first - 1, " xml:space=\"preserve\"")
                }
                if (!f.code.startsWith(" ")) cuts += Xml.Cut(f.codePieces.first().first, f.codePieces.first().first, " ")
                if (!f.code.endsWith(" ")) cuts += Xml.Cut(f.codePieces.last().last + 1, f.codePieces.last().last + 1, " ")
                n++
            }
            if (cuts.isNotEmpty()) out = out.with(p.name, Xml.cut(p.xml, cuts))
        }
        return out to n
    }

    /** [done] and [left] with the mending added: a change always hands over a document whose fields Word's Zotero finds. */
    private fun change(changed: WordFile, done: ArrayList<String>, left: List<String>): WordChange {
        val (out, n) = changed.mended()
        if (n > 0) done += "$n field${if (n == 1) "" else "s"} made findable again for Zotero in Word (a save in LibreOffice had taken the spaces around ${if (n == 1) "its code" else "their codes"})"
        return WordChange(out.checked(), done, left)
    }

    /** [restyled] with a CSL style: the text and the notes together, in the order a reader meets them. */
    private inner class Restyle(val hand: CslHand, val library: ReferenceLibrary?, val listOver: Boolean = false) {
        private val w = body.w
        private val done = ArrayList<String>(); private val left = ArrayList<String>()
        /** Where a note is called in the text. */
        private inner class Call(val part: Part, val id: String, val at: Int, val run: IntRange, val number: Int)
        private inner class Spot(val cited: Cited, val call: Call?)

        private fun calls(): List<Call> {
            val out = ArrayList<Call>()
            for (p in notes) { val tag = if (p.name.endsWith("endnotes.xml")) "$w:endnoteReference" else "$w:footnoteReference"; var n = 0
                for (t in Xml.tags(body.xml)) if (t.name == tag && !t.close) { val id = attr(t.text(body.xml), "id") ?: continue; val from = maxOf(body.xml.lastIndexOf("<$w:r>", t.from), body.xml.lastIndexOf("<$w:r ", t.from)); out += Call(p, id, t.from, from until Xml.closing(body.xml, from, "$w:r"), ++n) } }
            return out
        }
        private fun attr(tag: String, name: String) = Regex("""\s$w:$name\s*=\s*["']([^"']*)["']""").find(tag)?.groupValues?.get(1)
        /** The note [f] stands in: its element's place in the notes. */
        private fun noteOf(p: Part, at: Int): IntRange? { val tag = if (p.name.endsWith("endnotes.xml")) "${p.w}:endnote" else "${p.w}:footnote"; val from = maxOf(p.xml.lastIndexOf("<$tag ", at), p.xml.lastIndexOf("<$tag>", at)); return if (from < 0) null else (from until Xml.closing(p.xml, from, tag)).takeIf { at in it } }
        private fun end(p: Part, f: Field) = Xml.closing(p.xml, f.resultTo, "${p.w}:r")

        fun go(): WordChange {
            if (preferences?.bookmarks == true) return WordChange(this@WordFile, done, listOf("This document keeps its citations as bookmarks. In Zotero's Document Preferences choose Fields first; nothing was changed."))
            val calls = calls()
            val spots = citations.map { c -> Spot(c, if (c.part === body) null else noteOf(c.part, c.field.codeFrom)?.let { r -> val id = attr(c.part.xml.substring(r.first, c.part.xml.indexOf('>', r.first) + 1), "id"); calls.firstOrNull { it.part === c.part && it.id == id } }) }
                .filter { it.cited.part === body || it.call != null }.sortedWith(compareBy({ it.call?.at ?: it.cited.field.codeFrom }, { it.cited.field.codeFrom }))
            val live = spots.filter { s -> s.cited.live != null && s.cited.live.items.all { it.work != null } }
            (spots - live.toSet()).forEach { left += "\"${it.cited.shown}\": " + if (it.cited.kind == LiveField.Kind.OTHER) "another program's field, not read here" else "its work is not in the document" }
            if (live.isEmpty()) return WordChange(this@WordFile, done, left)
            // a note style: the numbers the notes will have once the citations of the text have theirs
            val places = (calls.map { it.at } + (if (hand.note) live.filter { it.call == null }.map { it.cited.field.codeFrom } else emptyList())).sorted()
            fun number(s: Spot): Int = if (s.call == null && !hand.note) 0 else places.indexOf(s.call?.at ?: s.cited.field.codeFrom) + 1
            val plan = LiveStyle.plan(live.map { it.cited.live!! }, hand, notes = live.map { number(it) }, library = library) { i -> if (live[i].cited.changedByHand || live[i].cited.live!!.keep) "changed by hand, left as written" else null }

            val cuts = HashMap<Part, ArrayList<Xml.Cut>>(); fun cut(p: Part, c: Xml.Cut) { cuts.getOrPut(p) { ArrayList() } += c }
            var count = 0; var toNotes = 0; var toText = 0; val fresh = StringBuilder()
            val foot = notes.firstOrNull { it.name.endsWith("footnotes.xml") }
            var next = (foot?.let { p -> Regex("<${p.w}:footnote\\b[^>]*\\s${p.w}:id=\"(-?\\d+)\"").findAll(p.xml).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull() } ?: 0).coerceAtLeast(0) + 1
            for ((i, s) in live.withIndex()) {
                val c = s.cited; val f = c.field; val o = plan.out[i]
                if (o.rich == null) { left += "\"${c.shown}\": ${o.why}"; continue }
                val code = LiveField.recode(f.code.toString(), o.citation!!)
                val kept = c.part.rewritable(f, paragraphs = false)
                if (kept == null || f.codePieces.isEmpty()) { left += "\"${c.shown}\": its field is built in a way not rewritten here"; continue }
                val base = raised(f.runProperties, false)
                val alone = s.call != null && noteOf(c.part, f.codeFrom)!!.let { r -> c.part.pieces.filter { it.xmlFrom in r }.all { it.inField || c.part.xml.substring(it.xmlFrom, it.xmlTo).isBlank() } && c.part.fields.count { it.codeFrom in r } == 1 }
                if (hand.note && s.call == null) {
                    // out of the text into a footnote; the blank before it goes, as a raised number stands on its word
                    val id = next++; val before = body.pieces.lastOrNull { it.xmlTo <= f.codeFrom }
                    if (before != null && !before.inField && before.paragraph == body.pieces.firstOrNull { it.xmlFrom >= f.codeFrom }?.paragraph && body.xml[before.xmlTo - 1] == ' ') cut(body, Xml.Cut(before.xmlTo - 1, before.xmlTo, ""))
                    cut(body, Xml.Cut(f.codeFrom, end(body, f), "<$w:r>${raised(base, true)}<$w:footnoteReference $w:id=\"$id\"/></$w:r>" + kept))
                    fresh.append("<$w:footnote $w:id=\"$id\"><$w:p>${if (hasStyle("FootnoteText")) "<$w:pPr><$w:pStyle $w:val=\"FootnoteText\"/></$w:pPr>" else ""}<$w:r>${raised("", true)}<$w:footnoteRef/></$w:r><$w:r><$w:t xml:space=\"preserve\"> </$w:t></$w:r>${begin("", code)}${run("", o.rich)}${end("")}</$w:p></$w:footnote>"); toNotes++; count++; continue
                }
                if (!hand.note && alone) {
                    val call = s.call!!; val before = body.pieces.lastOrNull { it.xmlTo <= call.run.first }
                    val gap = if (before == null || body.xml[before.xmlTo - 1].isWhitespace() || CslHand.raised(o.rich)) "" else "<$w:r><$w:t xml:space=\"preserve\"> </$w:t></$w:r>"
                    cut(body, Xml.Cut(call.run.first, call.run.last + 1, gap + begin("", code) + run("", o.rich) + end(""))); noteOf(c.part, f.codeFrom)!!.let { cut(c.part, Xml.Cut(it.first, it.last + 1, "")) }; toText++; count++; continue
                }
                if (o.rich.text == c.shown && code == f.code.toString()) continue
                f.codePieces.forEachIndexed { k, r -> cut(c.part, Xml.Cut(r.first, r.last + 1, if (k == 0) Xml.escaped(code) else "")) }
                cut(c.part, Xml.Cut(f.resultFrom, f.resultTo, run(base, o.rich) + kept)); count++
            }
            if (count > 0) done += "$count citation${if (count == 1) "" else "s"} written in ${hand.label}"
            done += misread(live.map { it.cited.live!! }) { plan.out[it].text }
            if (count > 0) done += plan.said
            if (toNotes > 0) done += "$toNotes of them put into footnotes"; if (toText > 0) done += "$toText of them taken out of their notes into the text"
            for (f in lists.take(1)) {
                val json = Regex("""\{.*\}""", RegexOption.DOT_MATCHES_ALL).find(f.code.toString())?.value?.let { try { Json.obj(Json.parse(it)) } catch (e: Json.Bad) { null } }
                val touched = listOf("uncited", "omitted", "custom").any { k -> (json?.get(k) as? Collection<*>)?.isNotEmpty() == true || (json?.get(k) as? Map<*, *>)?.isNotEmpty() == true }
                val kept = body.rewritable(f, paragraphs = true)
                if (!hand.listed) left += "${hand.label} has no list of works: the list is left as it is"
                else if (touched) left += "The list has works added, left out or rewritten by hand: left as it is (Zotero can refresh it)"
                else if (left.any { it.endsWith("its work is not in the document") }) left += "The list is left as it is: a citation's work is not in the document, and would be missing from it"
                else if (kept == null) left += "The list is built in a way not rewritten here: left as it is (Zotero can refresh it)"
                else if (!listOver && typedInList(f).isNotEmpty()) left += listLeft(typedInList(f))
                else { marked(f, plan.rich.map { it.text })?.forEach { cut(body, it) }; cut(body, Xml.Cut(f.resultFrom, f.resultTo, plan.rich.joinToString("</$w:p><$w:p>${f.paragraphProperties}") { run(f.runProperties, it) } + kept)); done += "the reference list written in ${hand.label} (${plan.rich.size} works)" }
            }
            if (cuts.isEmpty()) return change(this@WordFile, done, left)
            var out: WordFile = this@WordFile
            for ((p, l) in cuts) out = out.with(p.name, Xml.cut(p.xml, l))
            if (fresh.isNotEmpty()) out = out.withNotes(fresh.toString())
            return change(out.withPreferences(preferences?.withStyle(hand) ?: LivePreferences.of(hand)), done, left)
        }
        private fun hasStyle(id: String) = part(mainName.substringBeforeLast('/', "").let { if (it.isEmpty()) "styles.xml" else "$it/styles.xml" })?.contains("w:styleId=\"$id\"") == true
    }

    /** [notes] put at the end of the document's footnotes; a document that has none gets the part, with the two lines Word wants above them. */
    private fun withNotes(notes: String): WordFile {
        val dir = mainName.substringBeforeLast('/', ""); val name = if (dir.isEmpty()) "footnotes.xml" else "$dir/footnotes.xml"; val w = body.w
        part(name)?.let { old -> val at = old.lastIndexOf("</"); val ns = Part(name, old).w; return with(name, old.substring(0, at) + (if (ns == w) notes else notes.replace("<$w:", "<$ns:").replace("</$w:", "</$ns:").replace(" $w:", " $ns:")) + old.substring(at)) }
        val space = Regex("""xmlns:$w="([^"]*)"""").find(body.xml)?.groupValues?.get(1) ?: "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
        var out = with(name, "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n<$w:footnotes xmlns:$w=\"$space\"><$w:footnote $w:type=\"separator\" $w:id=\"-1\"><$w:p><$w:r><$w:separator/></$w:r></$w:p></$w:footnote><$w:footnote $w:type=\"continuationSeparator\" $w:id=\"0\"><$w:p><$w:r><$w:continuationSeparator/></$w:r></$w:p></$w:footnote>$notes</$w:footnotes>")
        val types = out.part("[Content_Types].xml") ?: throw NotWord("the document has no [Content_Types].xml")
        if (!types.contains("/$name\"")) out = out.with("[Content_Types].xml", Regex("<Types\\b([^>]*)/>").replace(types) { "<Types${it.groupValues[1]}></Types>" }.replace("</Types>", "<Override PartName=\"/$name\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.footnotes+xml\"/></Types>"))
        val relName = (if (dir.isEmpty()) "" else "$dir/") + "_rels/" + mainName.substringAfterLast('/') + ".rels"
        val rels = out.part(relName) ?: "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"></Relationships>"
        val type = if (space.contains("purl.oclc.org")) "http://purl.oclc.org/ooxml/officeDocument/relationships/footnotes" else "http://schemas.openxmlformats.org/officeDocument/2006/relationships/footnotes"
        return out.with(relName, Regex("<Relationships\\b([^>]*)/>").replace(rels) { "<Relationships${it.groupValues[1]}></Relationships>" }.replace("</Relationships>", "<Relationship Id=\"rIdEuNotes\" Type=\"$type\" Target=\"footnotes.xml\"/></Relationships>"))
    }

    private fun lead(prefix: String) = if (prefix.isBlank()) "" else prefix.trimEnd() + " "

    // ---- pieces of WordprocessingML --------------------------------------------------------------------------------

    private fun run(properties: String, text: Styled): String {
        val w = body.w
        return text.runs().joinToString("") { (s, italic) ->
            val p = if (!italic) properties else when {
                properties.isEmpty() -> "<$w:rPr><$w:i/></$w:rPr>"
                Regex("<$w:i[ /]").containsMatchIn(properties) -> properties
                // the order of a run's properties is fixed: italic comes after the style, the fonts and bold
                else -> Regex("^<$w:rPr[^>]*>(?:<$w:rStyle[^>]*/>)?(?:<$w:rFonts[^>]*/>)?(?:<$w:b(?: [^>]*)?/>)?(?:<$w:bCs(?: [^>]*)?/>)?").find(properties)!!.let { properties.replaceRange(it.range.last + 1, it.range.last + 1, "<$w:i/>") }
            }
            "<$w:r>$p<$w:t xml:space=\"preserve\">${Xml.escaped(s)}</$w:t></$w:r>"
        }
    }

    /** The stretches of a CSL style, each with every look it was given over the run's own. */
    private fun run(properties: String, text: Rich): String {
        val w = body.w; val sb = StringBuilder()
        for ((i, p) in text.parts.withIndex()) {
            if (i > 0 && p.kind.isNotEmpty() && !text.parts[i - 1].text.endsWith(" ")) sb.append("<$w:r>$properties<$w:t xml:space=\"preserve\"> </$w:t></$w:r>")
            for (r in p.runs) if (r.text.isNotEmpty()) sb.append("<$w:r>${dressed(properties, r.look)}<$w:t xml:space=\"preserve\">${Xml.escaped(r.text)}</$w:t></$w:r>")
        }
        return sb.toString()
    }
    private fun dressed(properties: String, l: Look): String {
        val w = body.w; val want = LinkedHashMap<String, String>()
        if (l.bold) want["b"] = "<$w:b/>"; if (l.italic) want["i"] = "<$w:i/>"; if (l.smallCaps) want["smallCaps"] = "<$w:smallCaps/>"; if (l.underline) want["u"] = "<$w:u $w:val=\"single\"/>"; if (l.up != 0) want["vertAlign"] = "<$w:vertAlign $w:val=\"${if (l.up > 0) "superscript" else "subscript"}\"/>"
        if (want.isEmpty()) return properties
        val inner = if (properties.isEmpty()) "" else properties.substring(properties.indexOf('>') + 1, properties.lastIndexOf("</"))
        // what the run has, piece by piece, with ours set among them in the order Word's format fixes
        val had = ArrayList<Pair<String, String>>(); var depth = 0; var from = 0
        for (t in Xml.tags(inner)) { if (t.close) { if (--depth == 0) had += t.name.substringAfter(':') to inner.substring(from, t.to) } else if (t.alone) { if (depth == 0) had += t.name.substringAfter(':') to t.text(inner) } else if (depth++ == 0) from = t.from }
        val all = (had.filter { it.first !in want } + want.toList()).sortedBy { (n, _) -> ORDER.indexOf(n).let { if (it < 0) ORDER.size else it } }
        return "<$w:rPr>" + all.joinToString("") { it.second } + "</$w:rPr>"
    }

    /** A run's properties with its text raised, or not: raised numbers must not leave raised names behind them. */
    private fun raised(properties: String, up: Boolean): String {
        val w = body.w
        val bare = properties.replace(Regex("""<$w:vertAlign[^>]*/>"""), "").replace("<$w:rPr></$w:rPr>", "")
        if (!up) return bare
        val v = "<$w:vertAlign $w:val=\"superscript\"/>"
        // near the end of the fixed order; only these may come after it
        val after = Regex("<$w:(rtl|cs|em|lang|eastAsianLayout|specVanish|oMath|rPrChange)\\b").find(bare)?.range?.first ?: bare.lastIndexOf("</$w:rPr>")
        return if (bare.isEmpty()) "<$w:rPr>$v</$w:rPr>" else bare.substring(0, after) + v + bare.substring(after)
    }

    private fun mark(type: String, properties: String) = "<${body.w}:r>$properties<${body.w}:fldChar ${body.w}:fldCharType=\"$type\"/></${body.w}:r>"
    private fun begin(properties: String, code: String) = mark("begin", properties) + "<${body.w}:r>$properties<${body.w}:instrText xml:space=\"preserve\">${Xml.escaped(code)}</${body.w}:instrText></${body.w}:r>" + mark("separate", properties)
    private fun end(properties: String) = mark("end", properties)

    /** A stretch of the document's text that becomes a field. [instead]: what it shall read; null: just what it reads now, in the look it has. */
    private class Span(val from: Int, val to: Int, val code: String, val instead: String?)

    private fun over(s: Span) = body.pieces.filter { it.from < s.to && it.from + it.length > s.from }

    /** Whether [s] can be one field: in one paragraph, outside every other field, and not half inside a link or a tracked change. */
    private fun holds(s: Span): Boolean {
        val over = over(s)
        if (over.isEmpty() || over.any { it.inField || !it.lone || it.paragraph < 0 } || over.map { it.paragraph }.distinct().size != 1 || text.substring(s.from, s.to).contains('\n')) return false
        val w = body.w
        val between = setOf("$w:hyperlink", "$w:ins", "$w:del", "$w:moveTo", "$w:sdt", "$w:sdtContent", "$w:smartTag", "$w:customXml", "$w:p")
        return Xml.tags(body.xml.substring(over.first().tagFrom, over.last().xmlTo)).none { it.name in between }
    }

    /** The changes that put fields at [spans] (apart from each other, in order), whatever runs Word has cut the text into: a run is closed where a field begins or ends and opened again with its own look. */
    private fun fieldsAt(spans: List<Span>): List<Xml.Cut> {
        val w = body.w
        val at = LinkedHashMap<Piece, ArrayList<Span>>()
        for (s in spans.sortedBy { it.from }) for (p in over(s)) at.getOrPut(p) { ArrayList() } += s
        return at.map { (p, here) ->
            val plain = text.substring(p.from, p.from + p.length)
            val open = "<$w:t xml:space=\"preserve\">"; val close = "</$w:t></$w:r>"; val again = "<$w:r>${p.runProperties}$open"
            val sb = StringBuilder(open)
            var i = 0
            for (s in here) {
                val from = maxOf(0, s.from - p.from); val to = minOf(p.length, s.to - p.from)
                sb.append(Xml.escaped(plain.substring(i, from)))
                if (s.from >= p.from) { sb.append(close).append(begin(p.runProperties, s.code)).append(again); if (s.instead != null) sb.append(Xml.escaped(s.instead)) }
                if (s.instead == null) sb.append(Xml.escaped(plain.substring(from, to)))
                if (s.to <= p.from + p.length) sb.append(close).append(end(p.runProperties)).append(again)
                i = to
            }
            Xml.Cut(p.tagFrom, p.xmlTo, sb.append(Xml.escaped(plain.substring(i))).toString())
        }
    }

    // ---- the package ----------------------------------------------------------------------------------------------

    private fun with(name: String, xml: String): WordFile {
        val bytes = xml.toByteArray()
        return WordFile(if (parts.any { it.first == name }) parts.map { if (it.first == name) name to bytes else it } else parts + (name to bytes))
    }

    private fun withPreferences(p: LivePreferences): WordFile {
        val old = part(customName) ?: ("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n<Properties xmlns=\"http://schemas.openxmlformats.org/officeDocument/2006/custom-properties\" " +
            "xmlns:vt=\"http://schemas.openxmlformats.org/officeDocument/2006/docPropsVTypes\"></Properties>")
        var bare = Regex("""<property\b[^>]*\bname="ZOTERO_PREF_\d+"[^>]*>.*?</property>""", RegexOption.DOT_MATCHES_ALL).replace(old, "")
        bare = Regex("""<Properties\b([^>]*)/>""").replace(bare) { "<Properties${it.groupValues[1]}></Properties>" }
        val vt = Regex("""xmlns:(\w+)="[^"]*docPropsVTypes"""").find(bare)?.groupValues?.get(1)
        var pid = (Regex("""\bpid="(\d+)"""").findAll(bare).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull() ?: 1).coerceAtLeast(1)
        val ours = p.xml.chunked(255).mapIndexed { i, s ->
            val type = if (vt != null) "<$vt:lpwstr>" to "</$vt:lpwstr>" else "<vt:lpwstr xmlns:vt=\"http://schemas.openxmlformats.org/officeDocument/2006/docPropsVTypes\">" to "</vt:lpwstr>"
            "<property fmtid=\"{D5CDD505-2E9C-101B-9397-08002B2CF9AE}\" pid=\"${++pid}\" name=\"ZOTERO_PREF_${i + 1}\">${type.first}${Xml.escaped(s)}${type.second}</property>"
        }.joinToString("")
        var out = with(customName, bare.replace("</Properties>", "$ours</Properties>"))
        val types = out.part("[Content_Types].xml") ?: throw NotWord("the document has no [Content_Types].xml")
        if (!types.contains("/$customName")) out = out.with("[Content_Types].xml", types.replace("</Types>", "<Override PartName=\"/$customName\" ContentType=\"application/vnd.openxmlformats-officedocument.custom-properties+xml\"/></Types>"))
        val rels = out.part("_rels/.rels") ?: throw NotWord("the document has no _rels/.rels")
        if (!rels.contains("/custom-properties\"")) {
            val strict = rels.contains("purl.oclc.org")
            val type = if (strict) "http://purl.oclc.org/ooxml/officeDocument/relationships/customProperties" else "http://schemas.openxmlformats.org/officeDocument/2006/relationships/custom-properties"
            if (!rels.contains(type)) out = out.with("_rels/.rels", rels.replace("</Relationships>", "<Relationship Id=\"rIdEuPref\" Type=\"$type\" Target=\"$customName\"/></Relationships>"))
        }
        return out
    }

    /** A change that left the document's tags unpaired must never reach a file. */
    private fun checked(): WordFile = also { Xml.mustPair(it.body.xml); it.notes.forEach { n -> Xml.mustPair(n.xml) } }

    fun bytes(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> for ((name, data) in parts) { z.putNextEntry(ZipEntry(name)); z.write(data); z.closeEntry() } }
        return out.toByteArray()
    }

    class NotWord(message: String) : Exception(message)

    companion object {
        // A document is the person's own, but it may come from anyone: an archive that unfolds without end is refused.
        private const val MOST = 600L * 1024 * 1024
        private val ORDER = listOf("rStyle", "rFonts", "b", "bCs", "i", "iCs", "caps", "smallCaps", "strike", "dstrike", "outline", "shadow", "emboss", "imprint", "noProof", "snapToGrid", "vanish", "webHidden", "color", "spacing", "w", "kern", "position", "sz", "szCs", "highlight", "u", "effect", "bdr", "shd", "fitText", "vertAlign", "rtl", "cs", "em", "lang", "eastAsianLayout", "specVanish", "oMath", "rPrChange")

        fun read(bytes: ByteArray): WordFile {
            val parts = ArrayList<Pair<String, ByteArray>>()
            var total = 0L
            ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val out = ByteArrayOutputStream(); val buffer = ByteArray(65536)
                    while (true) { val n = z.read(buffer); if (n < 0) break; total += n; if (total > MOST) throw NotWord("the document unfolds to more than 600 MB"); out.write(buffer, 0, n) }
                    if (parts.any { it.first == e.name }) throw NotWord("the document holds the part ${e.name} twice")
                    parts += e.name to out.toByteArray()
                }
            }
            if (parts.isEmpty()) throw NotWord("this is not a Word document (.docx)")
            return WordFile(parts)
        }
    }
}

/** Just enough XML to find places in a text and change them without writing the rest anew. */
internal object Xml {
    class Tag(val name: String, val from: Int, val to: Int, val close: Boolean, val alone: Boolean) { fun text(xml: String): String = xml.substring(from, to) }
    class Cut(val from: Int, val to: Int, val new: String)

    /** Every tag in order. Comments, CDATA and processing instructions are stepped over; a > inside quotes is not an end. */
    fun tags(xml: String, start: Int = 0): Sequence<Tag> = sequence {
        var i = start
        while (true) {
            i = xml.indexOf('<', i)
            if (i < 0) break
            if (xml.startsWith("<!--", i)) { i = xml.indexOf("-->", i).let { if (it < 0) xml.length else it + 3 }; continue }
            if (xml.startsWith("<![CDATA[", i)) { i = xml.indexOf("]]>", i).let { if (it < 0) xml.length else it + 3 }; continue }
            if (xml.startsWith("<?", i)) { i = xml.indexOf("?>", i).let { if (it < 0) xml.length else it + 2 }; continue }
            if (xml.startsWith("<!", i)) throw WordFile.NotWord("the document declares its own XML names, which Word never does")
            var j = i + 1; var quote = '\u0000'
            while (j < xml.length) { val c = xml[j]; if (quote != '\u0000') { if (c == quote) quote = '\u0000' } else if (c == '"' || c == '\'') quote = c else if (c == '>') break; j++ }
            if (j >= xml.length) throw WordFile.NotWord("the document's XML ends inside a tag")
            val close = xml[i + 1] == '/'
            var k = if (close) i + 2 else i + 1
            val from = k
            while (k < j && !xml[k].isWhitespace() && xml[k] != '/') k++
            yield(Tag(xml.substring(from, k), i, j + 1, close, xml[j - 1] == '/'))
            i = j + 1
        }
    }

    /** Just after the end of the element that starts at [from]. */
    fun closing(xml: String, from: Int, name: String): Int {
        var depth = 0
        for (t in tags(xml, from)) if (t.name == name) { if (t.close) depth-- else if (!t.alone) depth++; if (depth == 0) return t.to }
        throw WordFile.NotWord("<$name> is never closed")
    }

    fun mustPair(xml: String) {
        val open = ArrayList<String>()
        for (t in tags(xml)) if (t.close) { check(open.isNotEmpty() && open.removeAt(open.size - 1) == t.name) { "tags would not pair at </${t.name}>" } } else if (!t.alone) open += t.name
        check(open.isEmpty()) { "<${open.last()}> would never close" }
    }

    /** [xml] with the cuts made. Two cuts at one place go in the order given; cuts over each other are refused. */
    fun cut(xml: String, cuts: List<Cut>): String {
        val sb = StringBuilder(xml.length + cuts.sumOf { it.new.length })
        var at = 0
        for (c in cuts.sortedWith(compareBy({ it.from }, { it.to }))) { check(c.from >= at) { "two changes at one place" }; sb.append(xml, at, c.from).append(c.new); at = c.to }
        return sb.append(xml, at, xml.length).toString()
    }

    fun escaped(s: String): String {
        val sb = StringBuilder(s.length + 16)
        for (c in s) when { c == '&' -> sb.append("&amp;"); c == '<' -> sb.append("&lt;"); c == '>' -> sb.append("&gt;"); c == '"' -> sb.append("&quot;"); c < ' ' && c != '\t' && c != '\n' && c != '\r' -> {}; else -> sb.append(c) }
        return sb.toString()
    }

    private val entity = Regex("&(#x[0-9a-fA-F]+|#\\d+|amp|lt|gt|quot|apos);")
    fun plain(s: String): String = if ('&' !in s) s else entity.replace(s) { m ->
        when (val e = m.groupValues[1]) { "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"
            else -> (if (e[1] == 'x') e.substring(2).toIntOrNull(16) else e.substring(1).toIntOrNull())?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) } ?: m.value }
    }
}
