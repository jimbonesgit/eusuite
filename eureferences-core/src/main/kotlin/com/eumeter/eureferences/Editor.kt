package com.eumeter.eureferences

import java.io.File

/**
 * EUREFERENCES INSIDE AN EDITOR (2026-12-19, docs/EUREFERENCES.md "In euoffice"). A document open in euoffice is
 * checked, cited into and restyled by these rules, never by a second copy of them in the editor's page: the page
 * hands over what the editor gives it (the body as Markdown, the live citations' codes) and gets back what to show
 * and what to write. The answers say WHERE in words, never in offsets the editor cannot use: a stretch of text with
 * enough of its paragraph around it to be found once ([Anchor]).
 *
 * The library is the window's own ([Shelf] in [dir], only ever read here) and, when the request says so, the person's
 * Zotero on this computer, read through [zotero] exactly as the window reads it. Nothing is written anywhere.
 */
class EditorDesk(private val dir: File, private val zotero: ZoteroFetch = ZoteroLocal, private val now: () -> Long = System::currentTimeMillis) {
    private var shelfStamp = -1L
    private var shelf: ListLibrary = ListLibrary(emptyList())
    private var shelfProblem: String? = null
    private var zoteroLib: ZoteroLibrary? = null
    private var zoteroAt = 0L
    private var merged: Pair<Any, ListLibrary>? = null

    /** What the page asked, answered. Never throws: anything unforeseen is said in [error]. */
    fun answer(req: Map<String, Any?>): Map<String, Any?> = try {
        when (Json.text(req["op"])) {
            "hello" -> library(req).let { (lib, notes) -> ok("works" to lib.works().size, "notes" to notes) }
            "search" -> search(req)
            "check" -> check(req)
            "cite" -> cite(req)
            "restyle" -> restyle(req)
            "styles" -> ok("styles" to Style.entries.map { mapOf("id" to it.name, "label" to it.label) })
            else -> mapOf("ok" to false, "error" to "unknown")
        }
    } catch (e: Exception) {
        mapOf("ok" to false, "error" to "Something went wrong in eureferences itself (${e.javaClass.simpleName}${e.message?.let { ": $it" }.orEmpty()}).")
    }

    private fun ok(vararg more: Pair<String, Any?>): Map<String, Any?> = linkedMapOf<String, Any?>("ok" to true).also { it.putAll(more) }

    // ── the library ──────────────────────────────────────────────────────

    /** The library to use now, and plain words about anything that could not be read. */
    private fun library(req: Map<String, Any?>): Pair<ReferenceLibrary, List<String>> {
        val notes = ArrayList<String>()
        val file = File(dir, "library.json")
        val stamp = if (file.exists()) file.lastModified() xor file.length() else 0L
        if (stamp != shelfStamp) {
            shelfStamp = stamp
            try { shelf = Shelf(dir) { _, _ -> throw IllegalStateException("the editor never writes the library") }.library(); shelfProblem = null }
            catch (e: Shelf.Damaged) { shelf = ListLibrary(emptyList()); shelfProblem = e.message }
        }
        shelfProblem?.let { notes += it }
        if (req["zotero"] != true) return shelf to notes
        try {
            val z = zoteroLib
            if (z == null) { zoteroLib = ZoteroLibrary.open(zotero); zoteroAt = now() }
            else if (now() - zoteroAt > 120_000) { z.refresh(); zoteroAt = now() }
        } catch (e: ZoteroUnavailable) { notes += (e.message ?: "Zotero could not be read.") }
        val z = zoteroLib ?: return shelf to notes
        val key = shelf to z.works()
        merged?.let { if (it.first == key) return it.second to notes }
        val ids = shelf.works().mapNotNull { Json.text(shelf.source(it)?.get("id")).ifEmpty { null } }.toSet()
        val dois = shelf.works().mapNotNull { if (it.doi.isEmpty()) null else normalDoi(it.doi) }.toSet()
        val extra = z.works().filter { w -> Json.text(z.source(w)?.get("id")) !in ids && (w.doi.isEmpty() || normalDoi(w.doi) !in dois) }
        val sources = HashMap<Work, Map<String, Any?>>()
        for (w in shelf.works()) shelf.source(w)?.let { sources[w] = it }
        for (w in extra) z.source(w)?.let { sources[w] = it }
        val lib = ListLibrary(shelf.works() + extra, sources)
        merged = key to lib
        return lib to notes
    }

    private fun idOf(lib: ReferenceLibrary, w: Work): String = Json.text(lib.source(w)?.get("id")).ifEmpty { ZoteroAddress.made(w) }

    private fun styleOf(req: Map<String, Any?>): Style? = Json.text(req["style"]).let { s -> Style.entries.firstOrNull { it.name == s } ?: Style.of(s) }

    private fun numbersOf(req: Map<String, Any?>): NumberForm? = Json.text(req["numbers"]).ifEmpty { null }?.let { NumberForm.of(it) }

    // ── search, for citing ───────────────────────────────────────────────

    private fun search(req: Map<String, Any?>): Map<String, Any?> {
        val (lib, notes) = library(req)
        val style = styleOf(req) ?: Style.APA7
        val q = Json.text(req["q"]).trim()
        val max = (req["max"] as? Double)?.toInt()?.coerceIn(1, 200) ?: 40
        val found = if (q.isEmpty()) lib.works().reversed() else lib.search(q).ifEmpty {
            when (val r = Resolver(lib).resolve(q)) { is Resolution.One -> listOf(r.work); is Resolution.Several -> r.candidates; else -> emptyList() }
        }
        return ok("works" to found.take(max).map { row(lib, it, style) }, "more" to (found.size > max), "total" to lib.works().size, "notes" to notes)
    }

    private fun row(lib: ReferenceLibrary, w: Work, style: Style): Map<String, Any?> {
        val e = Formatter.entryStyled(w, style)
        return mapOf("id" to idOf(lib, w), "line" to e.text, "html" to html(e), "cite" to Formatter.inText(w, style, 1))
    }

    // ── the check ────────────────────────────────────────────────────────

    /** A stretch of the text and enough of its paragraph on each side ([pre], [post]) to be found exactly once. */
    class Anchor(val pre: String, val text: String, val post: String) {
        fun map() = mapOf("pre" to pre, "text" to text, "post" to post)
    }

    private fun check(req: Map<String, Any?>): Map<String, Any?> {
        val (lib, notes) = library(req)
        val fromFile = Json.text(req["path"]).ifEmpty { null }
        val doc: Markdown.Plain = when {
            fromFile != null -> {
                val f = File(fromFile)
                if (!f.isFile || !f.name.lowercase().endsWith(".docx")) return mapOf("ok" to false, "error" to "Only a Word document (.docx) can be read from its file.")
                Markdown.Plain(WordFile.read(f.readBytes()).text, emptyList())
            }
            req["md"] != null -> Markdown.plain(Json.text(req["md"]))
            else -> Markdown.Plain(Json.text(req["text"]), emptyList())
        }
        val text = doc.text
        // the live citations' text as last written: not to be rewritten as typed text, nor crossed by an anchor
        val liveTexts = codes(req).mapNotNull { it.second?.plain?.ifBlank { null } }.distinct()
        val live = liveTexts.flatMap { t -> Regex(Regex.escape(t)).findAll(text).map { it.range.first until it.range.last + 1 }.toList() }
        val walls = doc.phantom + live
        val report = Matcher.check(text, lib.takeIf { it.works().isNotEmpty() })
        val asked = styleOf(req)
        val numbers = numbersOf(req)
        // the document's own style, by rule: of the kind it cites in (numbers, or names), the one that would change it least
        val numberedDoc = report.citations.count { it.kind == CiteKind.NUMBERED } * 2 > report.citations.size
        val proposals: Map<Style, List<Edit>> = if (lib.works().isEmpty()) emptyMap()
            else (if (asked != null) listOf(asked) else Style.entries.filter { it.numeric == numberedDoc }).associateWith { s -> Corrections.propose(text, lib, s, numbers).filter { e -> live.none { it.first < maxOf(e.end, e.start + 1) && e.start < it.last + 1 } } }
        val style = asked ?: proposals.minByOrNull { it.value.size }?.key ?: Style.APA7

        val findings = report.issues.map { issue ->
            val at = issue.ref?.let { anchor(text, walls, it.start, it.end) } ?: issue.entries.firstOrNull()?.let { anchor(text, walls, it.start, minOf(it.end, lineEnd(text, it.start))) }
            val out = linkedMapOf<String, Any?>("kind" to issue.kind.name, "message" to words(issue.message))
            at?.let { out["at"] = it.map() }
            if (issue.kind == IssueKind.CITED_NOT_LISTED && issue.ref != null && lib.works().isNotEmpty()) {
                when (val r = Resolver(lib).resolve(issue.ref, strict = false)) {
                    is Resolution.One -> { out["work"] = row(lib, r.work, style); if (r.note.isNotEmpty()) out["note"] = r.note }
                    is Resolution.Several -> out["candidates"] = r.candidates.take(8).map { row(lib, it, style) }
                    else -> {}
                }
            }
            out
        }
        val edits = (proposals[style] ?: emptyList()).mapNotNull { e -> edit(text, walls, e) }
        return ok(
            "style" to style.name, "styleLabel" to style.label, "guessed" to (asked == null && proposals.isNotEmpty()),
            "citations" to report.citations.size, "entries" to report.entries.size, "listFound" to (report.section != null),
            "findings" to findings, "corrections" to edits, "works" to lib.works().size, "notes" to notes,
        )
    }

    private fun lineEnd(text: String, from: Int) = text.indexOf('\n', from).let { if (it < 0) text.length else it }

    /** A proposal as the editor can carry it out: a stretch inside one paragraph replaced. An insertion takes a word beside it along. */
    private fun edit(text: String, walls: List<IntRange>, e: Edit): Map<String, Any?>? {
        var start = e.start; var end = e.end; var new = e.styled()
        if (start == end) {
            val ls = text.lastIndexOf('\n', start - 1) + 1; val le = lineEnd(text, start)
            when {
                le > start -> { end = le; new = new + text.substring(start, le) }                  // in front of what follows on the line
                start > ls -> { start = ls; new = Styled(text.substring(ls, e.start)) + new }     // after what stands before it
                else -> return null
            }
        }
        val old = text.substring(start, end)
        val at = if ('\n' in old) null else anchor(text, walls, start, end)
        return linkedMapOf(
            "old" to old, "new" to new.text, "html" to html(new), "reason" to words(e.reason),
            "runs" to new.runs().map { (t, i) -> mapOf("t" to t, "i" to i) },
            "at" to at?.map(), "whole" to (at != null),
        )
    }

    /** [start]..[end] with as much of its own paragraph around it as makes it unique, or null when nothing does. */
    internal fun anchor(text: String, walls: List<IntRange>, start: Int, end: Int): Anchor? {
        if (start >= end || end > text.length) return null
        val core = text.substring(start, end)
        if ('\n' in core) return null
        val ls = text.lastIndexOf('\n', start - 1) + 1; val le = lineEnd(text, end)
        // the context stops at the paragraph's edges and at whatever is not in the document as typed text
        val lo = maxOf(ls, walls.filter { it.last + 1 <= start && it.last + 1 > ls }.maxOfOrNull { it.last + 1 } ?: ls)
        val hi = minOf(le, walls.filter { it.first >= end && it.first < le }.minOfOrNull { it.first } ?: le)
        var a = start; var b = end
        fun count(s: String): Int { var n = 0; var i = text.indexOf(s); while (i >= 0) { n++; i = text.indexOf(s, i + 1) }; return n }
        while (count(text.substring(a, b)) > 1) {
            if (a == lo && b == hi) return null
            a = maxOf(lo, a - 12); b = minOf(hi, b + 12)
        }
        return Anchor(text.substring(a, start), core, text.substring(end, b))
    }

    // ── citing and restyling live citations ──────────────────────────────

    /** The codes the page sent, each with the citation read from it (null when it holds none this program reads). */
    private fun codes(req: Map<String, Any?>): List<Pair<String, LiveCitation?>> = Json.list(req["codes"]).map { Json.text(it) }.map { c ->
        c to LiveField.citation(if (c.trimStart().startsWith("ZOTERO_")) "ADDIN " + c.trim() else c)
    }

    /** A code as the editor keeps it: a field's without the space Zotero wants in Word (the editor adds it back on saving a .docx), a reference mark's as its name. */
    private fun asKept(c: LiveCitation, form: String, old: String?): String {
        val json = Json.line(c.json)
        return if (form == "mark") "ZOTERO_ITEM CSL_CITATION $json " + (old?.let { Regex("""RND\w+\s*$""").find(it)?.value } ?: ("RND" + LiveCitation.newId()))
        else (old?.let { LiveField.recode(it, c) } ?: LiveField.code(c)).trim()
    }

    private fun cite(req: Map<String, Any?>): Map<String, Any?> {
        val (lib, notes) = library(req)
        val style = styleOf(req) ?: Style.APA7
        val byId = lib.works().associateBy { idOf(lib, it) }
        val works = Json.list(req["ids"]).map { Json.text(it) }.map { byId[it] ?: return mapOf("ok" to false, "error" to "That work is no longer in the library. Search again.") }
        if (works.isEmpty()) return mapOf("ok" to false, "error" to "Choose a work to cite.")
        val place = Json.text(req["place"])
        val items = works.mapIndexed { i, w -> LiveItem.of(w, lib, place = if (i == works.lastIndex) place else "") }
        // numbers: the works already cited keep theirs, a new one takes the next; a restyle afterwards puts them in order of mention
        val before = codes(req).mapNotNull { it.second }
        val plan = LiveStyle.plan(before + LiveCitation.of(items, Styled("")), style, numbersOf(req) ?: NumberForm.SQUARE)
        val shown = plan.out.last().text ?: Formatter.bracket(works.map { Formatter.inText(it, style, 1) }, style)
        val c = LiveCitation.of(items, Styled(shown))
        return ok("code" to asKept(c, Json.text(req["form"]), null), "shown" to shown, "html" to esc(shown), "notes" to notes)
    }

    private fun restyle(req: Map<String, Any?>): Map<String, Any?> {
        val style = styleOf(req) ?: return mapOf("ok" to false, "error" to "Choose a style.")
        val form = Json.text(req["form"])
        val all = codes(req)
        val readable = all.withIndex().filter { it.value.second != null }
        val plan = LiveStyle.plan(readable.map { it.value.second!! }, style, numbersOf(req) ?: NumberForm.SQUARE) { i -> if (readable[i].value.second!!.keep) "kept as it was written by hand" else null }
        val left = ArrayList<String>()
        var changed = 0
        val fields = all.mapIndexed { k, (code, c) ->
            val i = readable.indexOfFirst { it.index == k }
            val o = if (i < 0) null else plan.out[i]
            if (o?.text == null) {
                left += "\"${c?.plain?.ifBlank { null } ?: "a citation"}\": ${o?.why ?: "another program's field, not read here"}"
                mapOf("code" to code, "shown" to (c?.plain ?: ""), "html" to esc(c?.plain ?: ""), "same" to true)
            } else {
                val same = o.text == c!!.plain
                if (!same) changed++
                mapOf("code" to asKept(o.citation!!, form, code), "shown" to o.text, "html" to (if (o.up) "<sup>${esc(o.text)}</sup>" else esc(o.text)), "same" to same)
            }
        }
        val lines = plan.lines
        return ok(
            "fields" to fields, "changed" to changed, "left" to left, "style" to style.name, "styleLabel" to style.label,
            "list" to mapOf("html" to lines.joinToString("") { "<p>" + html(it) + "</p>" }, "plain" to lines.joinToString("\n") { it.text }, "count" to lines.size,
                "code" to LiveField.bibliographyCode().trim()),
        )
    }

    companion object {
        /** The core's report lines as the panel shows them: no long dashes in what a person reads there. */
        fun words(s: String): String = s.replace(" — ", ": ").replace("—", ", ").replace(" – ", ", ")
        private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        fun html(s: Styled): String = s.runs().joinToString("") { (t, i) -> if (i) "<i>${esc(t)}</i>" else esc(t) }
    }
}

/**
 * THE EDITOR'S MARKDOWN AS PLAIN TEXT. euoffice hands a document's body over as Markdown (the engine's own writer,
 * sw/source/filter/md): every * _ ` [ ] # < > { } \ that is TEXT is written behind a backslash, so whatever stands bare
 * is markup and can be taken out by rule. One paragraph is one line here. What is markup but kept because the reader
 * of references needs it (a numbered list's "1. ") is kept and named in [Plain.phantom]: it is not in the document as
 * typed text, so nothing is ever searched for across it.
 */
object Markdown {
    class Plain(val text: String, val phantom: List<IntRange>)

    private val heading = Regex("""^ {0,3}#{1,6}\s+""")
    private val quote = Regex("""^ {0,3}>\s?""")
    private val bullet = Regex("""^\s*[-*+]\s+""")
    private val numbered = Regex("""^\s*\d{1,4}[.)]\s+""")

    fun plain(md: String): Plain {
        val out = StringBuilder()
        val phantom = ArrayList<IntRange>()
        for (raw in md.replace("\r\n", "\n").split('\n')) {
            var line = raw.trimEnd()
            if (line.isEmpty()) continue
            if (out.isNotEmpty()) out.append('\n')
            line = heading.replace(line, "")
            while (quote.containsMatchIn(line)) line = quote.replace(line, "")
            line = bullet.replace(line, "")
            numbered.find(line)?.let { m -> phantom += out.length until out.length + m.value.length; out.append(m.value); line = line.substring(m.value.length) }
            inline(line, out)
        }
        return Plain(out.toString(), phantom)
    }

    private fun inline(line: String, out: StringBuilder) {
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '\\' && i + 1 < line.length && !line[i + 1].isLetterOrDigit() && !line[i + 1].isWhitespace() -> { out.append(line[i + 1]); i += 2 }
                c == '*' || c == '_' || c == '`' -> i++
                c == '!' && i + 1 < line.length && line[i + 1] == '[' -> {
                    val close = closing(line, i + 1)
                    i = if (close > 0 && close + 1 < line.length && line[close + 1] == '(') line.indexOf(')', close).let { if (it < 0) line.length else it + 1 } else { out.append(c); i + 1 }
                }
                c == '[' -> {
                    val close = closing(line, i)
                    if (close > 0 && close + 1 < line.length && line[close + 1] == '(') {
                        inline(line.substring(i + 1, close), out)
                        val end = line.indexOf(')', close)
                        i = if (end < 0) line.length else end + 1
                    } else { out.append(c); i++ }
                }
                else -> { out.append(c); i++ }
            }
        }
    }

    /** The bare ] that closes the bare [ at [from], or -1. */
    private fun closing(line: String, from: Int): Int {
        var depth = 0; var i = from
        while (i < line.length) {
            when {
                line[i] == '\\' -> i++
                line[i] == '[' -> depth++
                line[i] == ']' -> { depth--; if (depth == 0) return i }
            }
            i++
        }
        return -1
    }
}
