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
     * citation went in). ONE RULE (docs/EUREFERENCES.md "Whose words a citation's are"): a citation is the person's when it no longer
     * reads as a program last wrote it, which the field itself says (`plainCitation`). What stands there now is told by the host:
     * "now", one text for each code (empty where it cannot be read), and then the rule is exact. A host that can only give the whole
     * document ("md" or "text") is answered by [HandWords]: the citations are looked for in their order, outside the list. In a
     * footnote, or where the document was handed over in part ("cut"), not finding it says nothing.
     */
    private fun changedByHand(req: Map<String, Any?>, all: List<Pair<String, LiveCitation?>>): Map<Int, String> {
        val out = LinkedHashMap<Int, String>(); val now = Json.list(req["now"]).map { Json.text(it) }
        val told = now.size == all.size
        if (told) for ((k, a) in all.withIndex()) { val was = a.second?.plain.orEmpty(); if (was.isNotBlank() && now[k].isNotBlank() && HandWords.squash(now[k]) != HandWords.squash(was)) out[k] = now[k] }
        // (told of every one of them: exact. Of some not, a citation put in since the file was saved: the text is asked about those, with the others looked for as they read now)
        if (told && now.none { it.isBlank() }) return out
        val whole = req["md"]?.let { Markdown.plain(Json.text(it)).text } ?: Json.text(req["text"]); if (whole.isBlank() || req["cut"] == true) return out
        val titles = all.flatMap { it.second?.items.orEmpty() }.mapNotNull { it.work?.title }
        val prose = HandWords.withoutList(whole, titles)
        for (k in HandWords.changed(prose, all.mapIndexed { k, (_, c) -> if (told && now[k].isNotBlank()) now[k].takeIf { c?.note == 0 } else c?.takeIf { it.plain.isNotBlank() && it.note == 0 }?.plain })) if (!told || now[k].isBlank()) out[k] = all[k].second!!.plain
        return out
    }

    private fun restyle(req: Map<String, Any?>): Map<String, Any?> {
        val style = styleOf(req) ?: return mapOf("ok" to false, "error" to "Choose a style.")
        // WHERE NOTHING CAN BE KNOWN, NOTHING IS WRITTEN, AND THAT IS SAID (the ninth walk, 2c): an editor that could hand over neither
        // what each citation reads as, nor the document's text, nor its file ("blind": a long document that is not a Word file) cannot
        // be told whose words any citation's are. Every one of them was written again, and none named.
        if (req["blind"] == true) return mapOf("ok" to false, "error" to "Nothing was written: what some citations read as now cannot be told here, so words you typed into one could be written over. The document is too long to be handed over at once and is no saved Word document, or it has citations that are not in its saved file yet. Save it as a Word document (.docx), then write them again.")
        val form = Json.text(req["form"])
        val all = codes(req)
        val readable = all.withIndex().filter { it.value.second != null }
        // the footnote each citation stands in, as the document counts them now; without them, what each says of itself
        val at = Json.list(req["at"]).map { (it as? Double)?.toInt() ?: 0 }.takeIf { it.size == all.size }
        val byHand = changedByHand(req, all)
        val now = Json.list(req["now"]).map { Json.text(it) }.takeIf { it.size == all.size }
        val plan = LiveStyle.plan(readable.map { it.value.second!! }, style, numbersOf(req), at?.let { a -> readable.map { a[it.index] } }, library = library(req).first) { i -> if (readable[i].value.second!!.keep) "kept as it was written by hand" else if (readable[i].index in byHand) "changed by hand, left as written" else null }
        val left = ArrayList<String>()
        var changed = 0
        val fields = all.mapIndexed { k, (code, c) ->
            val i = readable.indexOfFirst { it.index == k }
            val o = if (i < 0) null else plan.out[i]
            if (o?.text == null) {
                left += "\"${byHand[k]?.ifBlank { null } ?: c?.plain?.ifBlank { null } ?: "a citation"}\": ${o?.why ?: "another program's field, not read here"}"
                // WHAT IS LEFT IS GIVEN AS IT STANDS NOW, never as a program last wrote it: an editor that can only write every citation at
                // once (euoffice) writes this one too, and wrote "[2]" over "[2, my own words]" while naming it as left. "left" says it is
                // not to be written at all where the editor can pass over one; "known" is false where what stands there cannot be told
                // (only the whole text was given, and it is not in it as written): such an editor then writes nothing rather than over it.
                val stands = now?.get(k)?.ifBlank { null }; val known = stands != null || (c != null && k !in byHand)
                mapOf("code" to code, "shown" to (stands ?: c?.plain ?: ""), "html" to esc(stands ?: c?.plain ?: ""), "runs" to listOf(mapOf("t" to (stands ?: c?.plain ?: ""))), "same" to true, "left" to true, "known" to known)
            } else {
                val same = o.text == c!!.plain && o.citation!!.items.map { it.json } == c.items.map { it.json }
                if (!same) changed++
                mapOf("code" to asKept(o.citation!!, form, code), "shown" to o.text, "html" to (o.rich?.html() ?: if (o.up) "<sup>${esc(o.text)}</sup>" else esc(o.text)), "runs" to runs(o.rich, o.text, o.up), "same" to same)
            }
        }
        val lines = plan.lines
        // THE LIST: a line a person changed since it was written here is asked about before the list is written again ("listCode", "listNow": its field's
        // code and what it reads as now, from an editor that can give them; "listOver": the person said to write it)
        val listCode = Json.text(req["listCode"]); val typed = if (listCode.isEmpty()) emptyList() else LiveField.listByHand(listCode, Json.text(req["listNow"]))
        val keepList = typed.isNotEmpty() && req["listOver"] != true
        return ok(
            "fields" to fields, "changed" to changed, "left" to left, "said" to plan.said.map(::words), "style" to named(style, req), "styleLabel" to style.label, "note" to style.note,
            "list" to mapOf("html" to (if (plan.rich.isNotEmpty()) plan.rich.joinToString("") { "<p>" + line(it) + "</p>" } else lines.joinToString("") { "<p>" + html(it) + "</p>" }), "plain" to lines.joinToString("\n") { it.text }, "count" to lines.size,
                "code" to LiveField.listCode(listCode, lines.map { it.text }).trim(), "byHand" to typed, "keep" to keepList),
        )
    }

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

/**
 * WHICH CITATIONS NO LONGER READ AS A PROGRAM LAST WROTE THEM, WHERE ONLY THE DOCUMENT'S TEXT TELLS (docs/EUREFERENCES.md "Whose
 * words a citation's are"; the seventh walk, 2, and the eighth, 2). The text does not say where a field is, so:
 *
 * 1. THE LIST IS NO PLACE WHERE A CITATION STANDS, and it is known by what it must hold, the titles of the cited works one
 *    after another, whatever heading it stands under or none ([withoutList]).
 * 2. THE CITATIONS ARE LOOKED FOR IN THEIR ORDER: each as it was written, after the one before it and before the one after it,
 *    as many of them as can be found so. One that cannot is the person's. Of several that read alike and stand next to each
 *    other, with one too few in the text, nobody can say which was changed: all of them are left.
 * 3. A BRACKET NO PROGRAM WROTE, in the stretch between a citation's neighbours, that speaks of the same thing (one of its
 *    numbers, unless it counts a figure or a table there; its year with one of its names, or with no name at all) may be that citation with words typed into it, while what
 *    was found is the same words typed elsewhere. The text cannot say which. Writing over typed words is a loss and leaving a
 *    citation is not: it is left, and named.
 *
 * Not seen this way: a citation that is a raised number alone (every digit of the text reads like it); one rewritten into
 * words that share nothing with it while its old words are typed beside it; and words put before or after a citation that
 * does not begin or end with a bracket ("see [4]", "[1] for the coast"), which read as the sentence going on. A host that
 * gives each field's text sees all three.
 */
internal object HandWords {
    private val BRACKETS = Regex("[(\\[（［][^()\\[\\]（）［］\n]{1,400}[)\\]）］]")
    private val WORD = Regex("\\p{L}{3,}"); private val NUMBER = Regex("\\p{N}+")
    private fun years(s: String) = NUMBER.findAll(s).map { it.value }.filter { it.length == 4 }
    /** "(Figure 1)", "(n = 1)": a number that counts something else is no citation's number. */
    private val COUNTED = Regex("(?:\\b(?:fig|figure|figures|table|tables|tab|eq|equation|panel|box|appendix|step|abbildung|abb|tabelle|tableau|annexe|図|表)\\.?|[=<>≤≥±×])\\s*$")
    /** Words that stand in a citation without naming anybody. */
    private val PLAIN = setOf("and", "see", "also", "pages", "page", "vol", "chap", "chapter", "section", "sec", "para", "fig", "figure", "table", "note", "und", "siehe", "auch", "seite", "seiten", "voir", "aussi", "cité", "dans", "zit", "nach", "press", "forthcoming", "the", "with", "for", "from")
    fun squash(s: String): String = Platform.nfkd(s).filter { !it.isWhitespace() && it != '\u2060' && it != '\u200b' }.lowercase()
    private fun soft(s: String): String = Platform.nfkd(s).lowercase().replace(Regex("[\u2060\u200b]"), "")

    /** [whole] without its reference list: under a heading that says so, or else the last run of lines that each hold the title of a cited work. */
    fun withoutList(whole: String, titles: List<String>): String {
        RefList.find(whole)?.let { return whole.substring(0, it.headingStart) + "\n" + whole.substring(it.end) }
        val t = titles.map(::squash).filter { it.length >= 8 }.distinct(); if (t.isEmpty()) return whole
        val lines = whole.split('\n'); val holds = lines.map { l -> squash(l).let { q -> q.isNotEmpty() && t.any { it in q } } }
        // the last run of such lines (blank ones between them do not end it): two at least, or the one there can be
        var end = -1; var start = -1; var n = 0; var at = lines.size - 1
        // (a work stands in the list once: a line that holds a title the run has already is a sentence that names it, "(Berg, “Mud and Memory” 45)", and the list began below it)
        val had = HashSet<String>()
        while (at >= 0) { val mine = if (holds[at]) squash(lines[at]).let { q -> t.filter { it in q } } else emptyList()
            if (holds[at] && mine.none { it in had }) { if (end < 0) end = at; start = at; n++; had += mine } else if (lines[at].isNotBlank() && end >= 0) { if (n >= minOf(2, t.size)) break; end = -1; start = -1; n = 0; had.clear(); if (holds[at]) continue }; at-- }
        if (end < 0 || n < minOf(2, t.size)) return whole
        return (lines.subList(0, start) + lines.subList(end + 1, lines.size)).joinToString("\n")
    }

    private class Occ(val start: Int, val end: Int, val w: Int)
    /** What one citation found counts ([changed]): above any number of places that are not inside another's words. */
    private const val ONE = 2048

    /** [written]: what each citation read as when it was last written, in the document's order; null for one that is not looked for. Which of them are the person's now, or cannot be told from it. */
    fun changed(prose: String, written: List<String?>): Set<Int> {
        val out = LinkedHashSet<Int>()
        // the text squashed as the citations are, each place of it knowing where it stood
        val p0 = soft(prose); val sb = StringBuilder(p0.length); val from = IntArray(p0.length + 1)
        for ((i, c) in p0.withIndex()) if (!c.isWhitespace()) { from[sb.length] = i; sb.append(c) }
        from[sb.length] = p0.length; val text = sb.toString()
        val all = written.map { it?.let(::squash)?.ifEmpty { null } }
        // (a raised number alone is every digit of the text: it cannot be looked for)
        val fields = all.indices.filter { k -> all[k]?.let { w -> !w.all { it.isDigit() || it == ',' || it == '-' || it == '–' } } == true }
        if (fields.isEmpty()) return out
        val forms = fields.map { all[it]!! }.distinct(); val form = fields.map { forms.indexOf(all[it]!!) }
        val occ = ArrayList<Occ>()
        for ((w, f) in forms.withIndex()) { var at = text.indexOf(f); while (at >= 0) { occ += Occ(at, at + f.length, w); at = text.indexOf(f, at + f.length) } }
        occ.sortWith(compareBy({ it.start }, { it.end }))
        val n = fields.size; val m = occ.size
        // (too long to be laid in order: see below, after what a bracket speaks of)
        val long = n.toLong() * m > 6_000_000L || n > 500_000
        // the occurrence after [j] that does not stand inside it
        val next = IntArray(m) { j -> var lo = j + 1; var hi = m; while (lo < hi) { val mid = (lo + hi) / 2; if (occ[mid].start >= occ[j].end) hi = mid else lo = mid + 1 }; lo }
        // best[i][j]: how many of the citations from the i-th on can be found in order among the occurrences from the j-th on (each counts
        // ONE), and among as many, how many of them in a place that is not inside the words of a longer citation: "[2]" typed over and
        // "[2] for the coast" standing is the second found and the first not, never "[2]" found inside the second's words and written over
        val inner = BooleanArray(m); run { var far = -1; for (j in (0 until m).sortedWith(compareBy({ occ[it].start }, { -occ[it].end }))) { if (far >= occ[j].end) inner[j] = true else far = occ[j].end } }
        val one = IntArray(m) { j -> if (n < 2000 && !inner[j]) ONE + 1 else ONE }
        val best = if (long) emptyArray() else Array(n + 1) { IntArray(m + 1) }
        if (!long) for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) { var b = maxOf(best[i + 1][j], best[i][j + 1]); if (occ[j].w == form[i]) b = maxOf(b, one[j] + best[i + 1][next[j]]); best[i][j] = b }
        // WHAT A BRACKET SPEAKS OF
        fun speaksOf(b: MatchResult, was: String): Boolean {
            val open = was.firstOrNull(); if (open != null && "([（［".contains(open) && b.value[0] != open) return false
            val mine = years(was).toSet(); val names = WORD.findAll(was).map { it.value }.filter { it !in PLAIN }.toSet(); val words = WORD.findAll(b.value).map { it.value }.filter { it !in PLAIN }.toList()
            // by its year: with one of its names, with no name at all, or whatever it says where the citation itself names nobody ("(2021)")
            // (or by its names and nothing else: the year put right by hand, "(Berg, in press)", "(Berg)", "(see Berg)": the ninth walk, 2b)
            if (mine.isNotEmpty()) return years(b.value).any { it in mine } && (names.isEmpty() || words.isEmpty() || words.any { it in names }) || words.isNotEmpty() && words.all { it in names }
            // with no year in it: by one of its numbers (unless that counts a figure or a table there), or one of its names
            val numbers = NUMBER.findAll(was).map { it.value.trimStart('0') }.toSet()
            return NUMBER.findAll(b.value).any { it.value.trimStart('0') in numbers && !COUNTED.containsMatchIn(b.value.substring(0, it.range.first)) } || words.any { it in names }
        }
        fun inside(b: MatchResult, o: Occ) = b.range.first >= from[o.start] && b.range.last < from[o.end]
        val brackets = BRACKETS.findAll(p0).toList(); val wasOf = fields.map { soft(written[it]!!).trim() }
        // (brackets that stand in no place where a citation's words stand at all: a person's, for certain)
        val covered = BooleanArray(p0.length + 1); for (o in occ) for (c in from[o.start] until from[o.end]) covered[c] = true
        val typed = brackets.filter { !covered[it.range.first] }
        if (long) {
            // TOO LONG TO BE LAID IN ORDER: by counting, each form as often in the text as there are citations of it; and, since counting
            // cannot see a citation typed into while its old words stand typed elsewhere, every citation of a form that a bracket of the
            // person's speaks of is left too (the ninth walk, 2c: above some 2,400 citations all were written again, and none named).
            // Where even that is too much to look through, none can be told, and all are left.
            if (typed.size.toLong() * forms.size > 20_000_000L) { out += fields; return out }
            val soft = forms.indices.map { w -> wasOf[form.indexOf(w)] }
            for (w in forms.indices) if (occ.count { it.w == w } < form.count { it == w } || typed.any { speaksOf(it, soft[w]) }) for (x in fields.indices) if (form[x] == w) out += fields[x]
            return out
        }
        // (and brackets that read as some citation was written, where that form stands more often than there are citations of it: one of
        // them is not a citation's, "(2021)" in "Durand (2021)" beside a live "(2021)")
        val often = forms.indices.filter { w -> occ.count { it.w == w } > form.count { it == w } }.mapTo(HashSet()) { forms[it] }
        val loose = if (often.isEmpty()) typed else brackets.filter { !covered[it.range.first] || squash(it.value) in often }
        val found = IntArray(n) { -1 }; var i = 0; var j = 0; var after = 0
        while (i < n && j < m) {
            // (where as many are found either way, the citation that a bracket of the person's speaks of, before the next place, is the one not found:
            // "[1, my own words] … [2, p. 59] … I typed [1]" leaves [1] and finds [2, p. 59], not the other way round)
            if (best[i][j] == best[i + 1][j] && loose.any { b -> b.range.first >= after && b.range.last < from[occ[j].start] && speaksOf(b, wasOf[i]) }) i++
            else if (occ[j].w == form[i] && best[i][j] == one[j] + best[i + 1][next[j]]) { found[i] = j; after = from[occ[j].end]; j = next[j]; i++ } else if (best[i][j] == best[i][j + 1]) j++ else i++
        }
        // not found; and beside one that is not, those that read like it with nothing else found between: which of them was changed cannot be told
        for (x in 0 until n) if (found[x] < 0) { out += fields[x]
            for (step in intArrayOf(-1, 1)) { var y = x + step; while (y in 0 until n && (form[y] == form[x] || found[y] < 0)) { if (form[y] == form[x]) out += fields[y]; y += step } } }
        // A BRACKET NO PROGRAM WROTE, between a citation's neighbours, that speaks of the same thing. One that stands inside the words of a
        // citation that was found was written with it ("[2]" in "[1], [2], [3]"), unless it reads exactly as some citation was written and that
        // form stands in the text more often than there are citations of it: then one of them was typed, nobody can say which, and each may be
        // another citation with its words changed, "(see Okoro 2020)" made "see Okoro (2020)" where "(2020)" is live elsewhere.
        val placed = (0 until n).filter { found[it] >= 0 }; val at = placed.map { occ[found[it]] }
        // (the same words inside a longer citation that was found, "[2]" in "see [2], [3, p. 39]", are that citation's and not one more of the form)
        val excess = forms.indices.filter { w -> occ.count { o -> o.w == w && at.none { p -> p.w != w && p.start <= o.start && o.end <= p.end } } > form.count { it == w } }.map { forms[it] }.toSet()
        val firm = placed.filter { all[fields[it]] !in excess }
        val writtenAt = BooleanArray(p0.length + 1); for (x in placed) { val o = occ[found[x]]; for (c in from[o.start] until from[o.end]) writtenAt[c] = true }
        val every = brackets.filter { !writtenAt[it.range.first] || squash(it.value) in excess }; if (every.isEmpty()) return out
        // (a citation that was not found stands somewhere between its neighbours that were: a bracket there that speaks of it is its seat, and is no doubt about another)
        val seats = HashSet<Int>()
        for (x in 0 until n) if (found[x] < 0) { val before = (x - 1 downTo 0).firstOrNull { found[it] >= 0 }; val next1 = (x + 1 until n).firstOrNull { found[it] >= 0 }
            val lo = before?.let { from[occ[found[it]].end] } ?: 0; val hi = next1?.let { from[occ[found[it]].start] } ?: p0.length
            every.firstOrNull { b -> b.range.first >= lo && b.range.last < hi && b.range.first !in seats && speaksOf(b, wasOf[x]) }?.let { seats += it.range.first } }
        val others = every.filter { it.range.first !in seats }; val byForm = occ.groupBy { it.w }
        for (x in placed) {
            // (its neighbours: the nearest found on each side whose place is certain, not one of a form that stands too often. Its own words, where
            // they stand a second time, typed, are no doubt about it: either of the two reads as it was written)
            val mine = all[fields[x]]; val same = byForm[form[x]].orEmpty()
            val lo = firm.lastOrNull { it < x }?.let { from[occ[found[it]].end] } ?: 0; val hi = firm.firstOrNull { it > x }?.let { from[occ[found[it]].start] } ?: p0.length
            if (others.any { b -> b.range.first >= lo && b.range.last < hi && squash(b.value) != mine && same.none { inside(b, it) } && speaksOf(b, wasOf[x]) }) out += fields[x]
        }
        return out
    }
}

