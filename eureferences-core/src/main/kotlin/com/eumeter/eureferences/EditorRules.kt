package com.eumeter.eureferences

/**
 * WHAT AN EDITOR ASKS OF THE RULES (docs/EUREFERENCES.md "In euoffice", "The add-ons"): check a document, search the
 * library, cite a work as Zotero's own live citation, write the live citations in a style. One request is a map, one
 * answer is a map (both JSON over the wire), and the places in the answers are words an editor can find ([Anchor]),
 * never offsets. Plain Kotlin and nothing of the JVM: euoffice's helper asks it through [EditorDesk], and the Word and
 * Google Docs add-ons run the very same file compiled to JavaScript (`eureferences/addins/`). [library] gives the
 * library to use for a request and plain words about anything that could not be read.
 */
class EditorRules(
    /** The person's folders and tags, when the library in use has any: citing can be narrowed to them. */
    private val arrangement: () -> Arrangement = { Arrangement() },
    /** The CSL styles at hand; without them the six the program writes by its own rules. */
    private val styles: () -> Styles? = { null },
    private val library: (Map<String, Any?>) -> Pair<ReferenceLibrary, List<String>>,
) {

    /** What the page asked, answered. Never throws: anything unforeseen is said in [error]. */
    fun answer(req: Map<String, Any?>): Map<String, Any?> = try {
        when (Json.text(req["op"])) {
            "hello" -> library(req).let { (lib, notes) -> ok("works" to lib.works().size, "notes" to notes) }
            "search" -> search(req)
            "places" -> places(req)
            "check" -> check(req)
            "cite" -> cite(req)
            "restyle" -> restyle(req)
            "publish" -> publish(req)
            "styles" -> styles(req)
            else -> mapOf("ok" to false, "error" to "unknown")
        }
    } catch (e: Styles.Unusable) {
        mapOf("ok" to false, "error" to e.message)
    } catch (e: Exception) {
        mapOf("ok" to false, "error" to "Something went wrong in eureferences itself (${e::class.simpleName}${e.message?.let { ": $it" }.orEmpty()}).")
    }

    private fun ok(vararg more: Pair<String, Any?>): Map<String, Any?> = linkedMapOf<String, Any?>("ok" to true).also { it.putAll(more) }

    private fun idOf(lib: ReferenceLibrary, w: Work): String = Json.text(lib.source(w)?.get("id")).ifEmpty { ZoteroAddress.made(w) }

    private fun styleOf(req: Map<String, Any?>): Hand? = Json.text(req["style"]).let { s ->
        if (s.isEmpty()) null else styles()?.let { l -> try { l.hand(s, Json.text(req["lang"])) } catch (e: Styles.Unusable) { Style.of(s)?.let { o -> l.hand(o.name, Json.text(req["lang"])) } ?: throw e } } ?: Style.entries.firstOrNull { it.name == s } ?: Style.of(s) }
    private fun usual(req: Map<String, Any?>): Hand = styles()?.handOrNull("apa", Json.text(req["lang"])) ?: Style.APA7
    /** The six a document is compared with to see what it is written in. */
    private fun guesses(req: Map<String, Any?>): List<Hand> = styles()?.let { l -> Styles.OLD.keys.mapNotNull { l.handOrNull(it, Json.text(req["lang"])) } } ?: Style.entries
    /** A style's name as the page knows it: one that has not heard of the others is told the old one. */
    private fun named(h: Hand, req: Map<String, Any?>): String = if (h is CslHand && req["csl"] != true) Styles.OLD.entries.firstOrNull { it.value == h.id }?.key ?: h.id else h.id

    /** The styles to choose from: found by words, or what was used lately first. Without "csl" the first six alone. */
    private fun styles(req: Map<String, Any?>): Map<String, Any?> {
        val l = styles(); if (l == null || req["csl"] != true) return ok("styles" to Style.entries.map { mapOf("id" to it.name, "label" to it.label) })
        val all = l.all(); val found = Styles.find(all, Json.text(req["q"]), Json.list(req["recent"]).map { Json.text(it) })
        return ok("styles" to found.take((req["max"] as? Double)?.toInt()?.coerceIn(1, 500) ?: 60).map { mapOf("id" to it.id, "label" to it.title, "kind" to it.kind, "field" to it.field, "own" to it.where) }, "total" to all.size, "languages" to l.languages)
    }

    private fun numbersOf(req: Map<String, Any?>): NumberForm? = Json.text(req["numbers"]).ifEmpty { null }?.let { NumberForm.of(it) }

    // ── search, for citing ───────────────────────────────────────────────

    private fun search(req: Map<String, Any?>): Map<String, Any?> {
        val (lib, notes) = library(req)
        val style = styleOf(req) ?: usual(req)
        val q = Json.text(req["q"]).trim()
        val max = (req["max"] as? Double)?.toInt()?.coerceIn(1, 200) ?: 40
        val here = narrowed(req, lib)
        val found = if (q.isEmpty()) lib.works().reversed().filter(here) else lib.search(q).filter(here).ifEmpty {
            if (Json.text(req["folder"]).isNotEmpty() || Json.text(req["tag"]).isNotEmpty()) emptyList() else when (val r = Resolver(lib).resolve(q)) { is Resolution.One -> listOf(r.work); is Resolution.Several -> r.candidates; else -> emptyList() }
        }
        return ok("works" to found.take(max).map { row(lib, it, style) }, "more" to (found.size > max), "total" to lib.works().size, "notes" to notes)
    }

    /** Whether a work stands in the folder asked for (or one inside it; a saved search answers as such) and has the tag. */
    private fun narrowed(req: Map<String, Any?>, lib: ReferenceLibrary): (Work) -> Boolean {
        val folder = Json.text(req["folder"]); val tag = Json.text(req["tag"])
        if (folder.isEmpty() && tag.isEmpty()) return { true }
        val a = arrangement(); val f = a.folder(folder)
        val inFolder = if (f == null) null else Placed.test(f, a, inside = true)
        return { w -> val x = a.of(idOf(lib, w)); (tag.isEmpty() || x.tagged(tag)) && (folder.isEmpty() || inFolder != null && inFolder(Placed(lib.source(w) ?: CslJson.item(w), w, x))) }
    }

    /** The folders in the person's order, each with how deep it stands, and the tags, coloured ones first and then the most used. */
    private fun places(req: Map<String, Any?>): Map<String, Any?> {
        val (lib, notes) = library(req); val a = arrangement()
        val known = lib.works().map { idOf(lib, it) }.toSet(); val uses = HashMap<String, Int>()
        for ((id, x) in a.about) if (id in known) for (t in x.tags) uses[t.name] = (uses[t.name] ?: 0) + 1
        val tags = a.colours.keys.filter { it in uses } + uses.entries.filter { it.key !in a.colours }.sortedByDescending { it.value }.map { it.key }
        return ok("folders" to a.tree().map { (f, d) -> mapOf("id" to f.id, "name" to f.name, "depth" to d) }, "tags" to tags.take(200), "notes" to notes)
    }

    private fun row(lib: ReferenceLibrary, w: Work, style: Hand): Map<String, Any?> {
        if (style is CslHand) { val s = style.show(w, lib.source(w)); val e = s.entry ?: s.inText; return mapOf("id" to idOf(lib, w), "line" to e.text, "html" to e.html(), "cite" to CslHand.plain(s.inText)) }
        style as Style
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
        val doc: Markdown.Plain = when {
            req["md"] != null -> Markdown.plain(Json.text(req["md"]))
            else -> Markdown.Plain(Json.text(req["text"]), emptyList())
        }
        val text = doc.text
        // the live citations' text as last written: not to be rewritten as typed text, nor crossed by an anchor
        // ("shown": the text of live citations a host keeps otherwise, such as Zotero's links in Google Docs)
        val liveTexts = (codes(req).mapNotNull { it.second?.plain?.ifBlank { null } } + Json.list(req["shown"]).map { Json.text(it) }.filter { it.isNotBlank() }).distinct()
        val live = liveTexts.flatMap { t -> Regex(Regex.escape(t)).findAll(text).map { it.range.first until it.range.last + 1 }.toList() }
        val walls = doc.phantom + live
        val report = Matcher.check(text, lib.takeIf { it.works().isNotEmpty() })
        val asked = styleOf(req)
        val numbers = numbersOf(req)
        // the document's own style, by rule: of the kind it cites in (numbers, or names), the one that would change it least
        val numberedDoc = report.citations.count { it.kind == CiteKind.NUMBERED } * 2 > report.citations.size
        val proposals: Map<Hand, List<Edit>> = if (lib.works().isEmpty()) emptyMap()
            else (if (asked != null) listOf(asked) else guesses(req).filter { it.numeric == numberedDoc }).associateWith { s -> Corrections.propose(text, lib, s, numbers).filter { e -> live.none { it.first < maxOf(e.end, e.start + 1) && e.start < it.last + 1 } } }
        val style = asked ?: proposals.minByOrNull { it.value.size }?.key ?: usual(req)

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
        // live citations that read as another work than the one they carry (what a version before wrote): written again they are right
        val carried = codes(req).mapNotNull { it.second }
        val misread = LiveStyle.misread(carried).map { (n, w) -> val t = carried[n].plain
            linkedMapOf<String, Any?>("kind" to "READS_AS_ANOTHER", "message" to words("\"$t\" carries ${w.label()}, and its text names another work. Write the live citations again and it says its own.")).also { o -> text.indexOf(t).takeIf { it >= 0 && t.isNotBlank() }?.let { at -> anchor(text, doc.phantom, at, at + t.length)?.let { a -> o["at"] = a.map() } } } }
        // live citations of a preprint whose published version the library knows: said here, changed only by "publish"
        val index = PublishedCites(lib)
        val live2 = if (!index.any) emptyList() else codes(req).mapNotNull { it.second }.flatMap { c -> index.cited(c).map { c to it } }
        val preprints = live2.distinctBy { it.second.from }.map { (c, s) ->
            linkedMapOf<String, Any?>("kind" to "PREPRINT_CITED_LIVE", "message" to words("${s.from.label()}: ${s.why}. ${live2.count { it.second.from == s.from }.let { n -> if (n == 1) "1 live citation cites" else "$n live citations cite" }} the preprint" + if (s.inZotero) "" else "; the published version is not in Zotero, so the field would carry the work itself")).also { o -> c.plain.takeIf { it.isNotBlank() }?.let { t -> text.indexOf(t).takeIf { it >= 0 }?.let { at -> anchor(text, doc.phantom, at, at + t.length)?.let { a -> o["at"] = a.map() } } } }
        }
        return ok(
            "preprints" to preprints.size, "preprintCitations" to live2.size,
            "style" to named(style, req), "styleLabel" to style.label, "guessed" to (asked == null && proposals.isNotEmpty()),
            "citations" to report.citations.size, "entries" to report.entries.size, "listFound" to (report.section != null),
            "findings" to (findings + misread + preprints), "corrections" to edits, "works" to lib.works().size, "notes" to notes,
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
        val style = styleOf(req) ?: usual(req)
        val byId = lib.works().associateBy { idOf(lib, it) }
        // "cites": each work with its own place, words around it, and whether its names are left out; or plain "ids" and one "place"
        val cites = Json.list(req["cites"]).mapNotNull { Json.obj(it) }
        val works = (if (cites.isNotEmpty()) cites.map { it["id"] } else Json.list(req["ids"])).map { Json.text(it) }.map { byId[it] ?: return mapOf("ok" to false, "error" to "That work is no longer in the library. Search again.") }
        if (works.isEmpty()) return mapOf("ok" to false, "error" to "Choose a work to cite.")
        val place = Json.text(req["place"]); val note = (req["note"] as? Double)?.toInt() ?: 0
        val items = works.mapIndexed { i, w ->
            val c = cites.getOrNull(i) ?: return@mapIndexed LiveItem.of(w, lib, place = if (i == works.lastIndex) place else "")
            val at = LiveItem.of(w, lib, Json.text(c["prefix"]), Json.text(c["place"]), suppressAuthor = c["suppress"] == true); val label = Json.text(c["label"]); val after = Json.text(c["suffix"])
            LiveItem(at.json + (if (label.isNotEmpty() && "locator" in at.json) mapOf("label" to label, "locator" to Json.text(c["place"]).trim()) else emptyMap()) + (if (after.isNotBlank()) mapOf("suffix" to after) else emptyMap()))
        }
        // numbers: the works already cited keep theirs, a new one takes the next; a restyle afterwards puts them in order of mention
        val before = codes(req).mapNotNull { it.second }
        val plan = LiveStyle.plan(before + LiveCitation.of(items, Styled(""), note), style, numbersOf(req), library = lib)
        val out = plan.out.last(); val shown = out.text ?: (style as? Style)?.let { s -> Formatter.bracket(works.map { Formatter.inText(it, s, 1) }, s) } ?: return mapOf("ok" to false, "error" to "In ${style.label} this citation has nothing to show: give it a page, or leave its names in.")
        val c = LiveCitation.of(items, out.rich?.styled() ?: Styled(shown), note)
        return ok("code" to asKept(c, Json.text(req["form"]), null), "shown" to (out.rich?.let { CslHand.plain(it) } ?: shown), "html" to (out.rich?.html() ?: esc(shown)), "runs" to runs(out.rich, shown), "note" to style.note, "notes" to notes)
    }

    /**
     * Live citations of preprints pointed at their published versions ([PublishedCites]) and every live citation written
     * anew, answered as [restyle] answers so a host carries it out the same way. Asked for by the person, never by itself.
     */
    private fun publish(req: Map<String, Any?>): Map<String, Any?> {
        val (lib, _) = library(req); val index = PublishedCites(lib)
        val swaps = ArrayList<PublishedCites.Swap>(); val touched = HashSet<Int>()
        val codes = Json.list(req["codes"]).map { Json.text(it) }.mapIndexed { k, code ->
            val c = LiveField.citation(if (code.trimStart().startsWith("ZOTERO_")) "ADDIN " + code.trim() else code) ?: return@mapIndexed code
            if (c.keep || !index.any) return@mapIndexed code
            val (now, s) = index.of(c) ?: return@mapIndexed code
            swaps += s; touched += k; LiveField.recode(code, now)
        }
        if (swaps.isEmpty()) return mapOf("ok" to false, "error" to "No live citation here is of a preprint whose published version is in your library.")
        val out = restyle(req + ("codes" to codes)); if (out["ok"] != true) return out
        val fields = Json.list(out["fields"]).mapIndexed { k, f -> if (k in touched) LiveField.strings(f as Map<*, *>) + ("same" to false) else f }
        val works = swaps.distinctBy { it.from }
        return out + mapOf("fields" to fields, "changed" to fields.count { (it as? Map<*, *>)?.get("same") == false }, "published" to works.map { mapOf("from" to it.from.label(), "to" to it.to.label(), "why" to it.why, "inZotero" to it.inZotero) },
            "said" to words("${touched.size} citation${if (touched.size == 1) "" else "s"} of ${works.size} preprint${if (works.size == 1) "" else "s"} now cite${if (touched.size == 1) "s" else ""} the published version." + (works.filter { !it.inZotero }.takeIf { it.isNotEmpty() }?.let { l -> " Not in Zotero: " + l.joinToString("; ") { it.to.label() } + ". The document carries the work itself; add it in Zotero to have it linked there." } ?: "")))
    }

    /**
     * WORDS A PERSON TYPED IN A CITATION ARE THEIRS (the sixth walk, 9: "(Berg, 2021, my own words)" was "(Berg, 2021b)" after the next
     * citation went in). The field says what a program wrote last; what stands there now is told by the host: "now", one text for
     * each code (empty where it cannot be read), or the whole document as "md" or "text", in which what was written last is then no longer
     * found. In a footnote, or where the document was handed over in part ("cut"), not finding it says nothing.
     */
    private fun changedByHand(req: Map<String, Any?>, all: List<Pair<String, LiveCitation?>>): Map<Int, String> {
        fun squash(s: String) = Platform.nfkd(s).filter { !it.isWhitespace() && it != '\u2060' && it != '\u200b' }.lowercase()
        val out = LinkedHashMap<Int, String>(); val now = Json.list(req["now"]).map { Json.text(it) }
        if (now.size == all.size) { for ((k, a) in all.withIndex()) { val was = a.second?.plain.orEmpty(); if (was.isNotBlank() && now[k].isNotBlank() && squash(now[k]) != squash(was)) out[k] = now[k] }; return out }
        val whole = req["md"]?.let { Markdown.plain(Json.text(it)).text } ?: Json.text(req["text"]); if (whole.isBlank() || req["cut"] == true) return out
        // the list has every number at the head of its entry, and is no place where a citation stands
        val list = RefList.find(whole); val prose = if (list == null) whole else whole.substring(0, list.headingStart) + "\n" + whole.substring(list.end); val text = squash(prose)
        val live = all.mapNotNull { it.second?.plain?.let(::squash)?.ifEmpty { null } }.toSet()
        // every bracket of the text that no program wrote as it stands: a citation somebody wrote in is among them
        fun soft(s: String) = Platform.nfkd(s).lowercase().replace(Regex("[\u2060\u200b]"), "").replace(Regex("\\s+"), " ")
        val others = BRACKETS.findAll(prose).map { it.value }.filter { squash(it) !in live }.map(::soft).toList()
        fun core(s: String) = soft(s).trim().trim('(', ')', '[', ']', '（', '）', '［', '］').trim()
        /** A bracket that holds all that [c] says as words of its own, and more: "[1, my words]" does [1], "[12]" does not. */
        fun holds(c: String) = Regex((if (c[0].isDigit()) "(?<!\\p{N})" else "(?<!\\p{L})") + c.split(' ').joinToString("\\s*") { Regex.escape(it) } + (if (c.last().isDigit()) "(?!\\p{N})" else "(?!\\p{L})"))
        for ((was, l) in all.withIndex().filter { (_, a) -> a.second?.let { it.plain.isNotBlank() && it.note == 0 } == true }.groupBy { squash(it.value.second!!.plain) }) {
            var n = 0; var at = text.indexOf(was); while (at >= 0) { n++; at = text.indexOf(was, at + was.length) }
            val c = core(l[0].value.second!!.plain); val numbers = c.none { it.isLetter() }
            // (a bracket of numbers alone is another citation, "[1, 2]"; words in it are somebody's)
            val written = c.isNotEmpty() && holds(c).let { h -> others.any { b -> h.containsMatchIn(b) && (!numbers || b.any { it.isLetter() }) } }
            // one too few of them: one was changed, and of several that read alike, which cannot be told. As many as there should be, or more: the
            // same words may stand in the text as typed, so where a bracket with more in it is there too, it cannot be told either
            if (n < l.size || n > l.size && written) for (x in l) out[x.index] = x.value.second!!.plain }
        return out
    }

    private fun restyle(req: Map<String, Any?>): Map<String, Any?> {
        val style = styleOf(req) ?: return mapOf("ok" to false, "error" to "Choose a style.")
        val form = Json.text(req["form"])
        val all = codes(req)
        val readable = all.withIndex().filter { it.value.second != null }
        // the footnote each citation stands in, as the document counts them now; without them, what each says of itself
        val at = Json.list(req["at"]).map { (it as? Double)?.toInt() ?: 0 }.takeIf { it.size == all.size }
        val byHand = changedByHand(req, all)
        val plan = LiveStyle.plan(readable.map { it.value.second!! }, style, numbersOf(req), at?.let { a -> readable.map { a[it.index] } }, library = library(req).first) { i -> if (readable[i].value.second!!.keep) "kept as it was written by hand" else if (readable[i].index in byHand) "changed by hand, left as written" else null }
        val left = ArrayList<String>()
        var changed = 0
        val fields = all.mapIndexed { k, (code, c) ->
            val i = readable.indexOfFirst { it.index == k }
            val o = if (i < 0) null else plan.out[i]
            if (o?.text == null) {
                left += "\"${byHand[k]?.ifBlank { null } ?: c?.plain?.ifBlank { null } ?: "a citation"}\": ${o?.why ?: "another program's field, not read here"}"
                mapOf("code" to code, "shown" to (c?.plain ?: ""), "html" to esc(c?.plain ?: ""), "same" to true)
            } else {
                val same = o.text == c!!.plain && o.citation!!.items.map { it.json } == c.items.map { it.json }
                if (!same) changed++
                mapOf("code" to asKept(o.citation!!, form, code), "shown" to o.text, "html" to (o.rich?.html() ?: if (o.up) "<sup>${esc(o.text)}</sup>" else esc(o.text)), "runs" to runs(o.rich, o.text, o.up), "same" to same)
            }
        }
        val lines = plan.lines
        return ok(
            "fields" to fields, "changed" to changed, "left" to left, "said" to plan.said.map(::words), "style" to named(style, req), "styleLabel" to style.label, "note" to style.note,
            "list" to mapOf("html" to (if (plan.rich.isNotEmpty()) plan.rich.joinToString("") { "<p>" + line(it) + "</p>" } else lines.joinToString("") { "<p>" + html(it) + "</p>" }), "plain" to lines.joinToString("\n") { it.text }, "count" to lines.size,
                "code" to LiveField.bibliographyCode().trim()),
        )
    }

    private val BRACKETS = Regex("[(\\[（［][^()\\[\\]（）［］\n]{1,400}[)\\]）］]")

    companion object {
        /** The core's report lines as the panel shows them: no long dashes in what a person reads there. */
        fun words(s: String): String = s.replace(" — ", ": ").replace("—", ", ").replace(" – ", ", ")
        /** An entry in one line: a number at the margin is followed by a blank. */
        fun line(r: Rich): String = Rich(listOf(Rich.Part("", r.parts.flatMapIndexed { i, p -> if (i > 0) listOf(Rich.Run(" ", Look())) + p.runs else p.runs }))).html()
        /** Piece by piece for an editor that takes no HTML: t the text, and i b u s (small capitals) and v (1 raised, -1 lowered) where they are. */
        private fun runs(r: Rich?, text: String, up: Boolean = false): List<Map<String, Any?>> = r?.parts?.flatMap { it.runs }?.map { x ->
            linkedMapOf<String, Any?>("t" to x.text).also { m -> if (x.look.italic) m["i"] = true; if (x.look.bold) m["b"] = true; if (x.look.underline) m["u"] = true; if (x.look.smallCaps) m["s"] = true; if (x.look.up != 0) m["v"] = x.look.up }
        } ?: listOf(if (up) mapOf("t" to text, "v" to 1) else mapOf("t" to text))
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
