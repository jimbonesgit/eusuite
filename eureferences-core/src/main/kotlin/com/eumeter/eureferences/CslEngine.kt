package com.eumeter.eureferences

/** One work in one citation. [label]: what [locator] is a number of, in CSL's words (page, chapter, paragraph…). */
data class CslCite(val id: String, val locator: String = "", val label: String = "page", val prefix: String = "", val suffix: String = "", /** The year alone: the name stands in the sentence. */ val withoutNames: Boolean = false, /** The name alone, for a sentence. */ val onlyNames: Boolean = false)

/** The works cited at one place. [note]: the number of the footnote it stands in, 0 in the text. */
class CslCluster(val cites: List<CslCite>, val note: Int = 0)

/** A document's citations and its reference list, written. */
class CslWritten(val citations: List<Rich>, val entries: List<Entry>, /** A work's number, for styles that cite by number. */ val numbers: Map<String, Int>, val suffixes: Map<String, String>) { class Entry(val id: String, val text: Rich) }

/**
 * A CSL 1.0.2 PROCESSOR OF OUR OWN: a style, a language and the works, and every citation and entry comes out as that
 * style writes it. Written from the specification; what another processor does where the specification is silent was
 * found by asking it from outside (docs/EUREFERENCES.md "The styles"). Plain Kotlin, also run by the add-ons.
 */
class CslEngine(val style: CslStyle, val words: CslWords, items: (String) -> Map<String, Any?>?) {
    private val source = items
    private val made = HashMap<String, CslItem?>()
    private fun item(id: String): CslItem? = made.getOrPut(id) { source(id)?.let { CslItem(it) } }

    private enum class Area { CITATION, LIST }
    private class R(val blob: Blob?, val called: Boolean, val got: Boolean)

    /** Where one work is being written. What is found out on the way is left in it. */
    private inner class At(val item: CslItem, val cite: CslCite, val area: Area, val state: State, val number: Int = 0, val position: Int = 0, val near: Boolean = false, val firstNote: Int = 0) {
        var sorting: XmlTree.Node? = null; var keyed = false
        val gone = HashSet<String>()
        /** The first names written: what they read, and each name of them. */
        var names: List<String>? = null; var shown: List<Shown> = emptyList(); var namesText: String = ""
        var first = true; var dated = false
        var hideNames = false; /** They were there and were left out: nothing stands in for them. */ var hidden = false; var hideYear = false; var onlyLetter = false
        /** The names of the entry before, for a style that writes a line for names that come again. */
        var before: List<String>? = null; var substitute: String? = null
        /** The <names> whose substitutes are being tried: names inside take its form where they bring none. */
        var parent: XmlTree.Node? = null
        /** What has been said while a substitute was tried. */
        var said: HashSet<String>? = null
    }
    private class Shown(val name: CslName, val short: String, val initials: Boolean)
    /** What setting works apart came to for one work. */
    private class State(val more: Int = 0, val given: Map<Int, Int> = emptyMap(), val flag: Boolean = false, val letter: String = "") {
        fun with(more: Int = this.more, given: Map<Int, Int> = this.given, flag: Boolean = this.flag, letter: String = this.letter) = State(more, given, flag, letter)
    }
    private val none = State()

    private val citation = style.citation; private val list = style.bibliography
    private val marks = words.marks

    // ── options that are handed down ─────────────────────────────────────

    private fun inherited(at: At, own: XmlTree.Node?, key: String, outer: String = key): String? = own?.get(key) ?: (if (at.area == Area.LIST) list else citation)?.get(outer) ?: style.root[outer]

    private val demote = style.root["demote-non-dropping-particle"] ?: "display-and-sort"
    private val hyphen = style.root["initialize-with-hyphen"] != "false"
    private val pages = style.root["page-range-format"].orEmpty()

    // ── writing nodes ────────────────────────────────────────────────────

    private fun box(n: XmlTree.Node, kids: List<Blob>, tag: Any? = null): Blob {
        val look = HashMap<String, String>(); for (k in LOOKS) n[k]?.let { look[k] = it }
        val q = n["quotes"] == "true"; val p = n["prefix"].orEmpty(); val s = n["suffix"].orEmpty(); val d = n["display"].orEmpty()
        if (look.isEmpty() && !q && p.isEmpty() && s.isEmpty() && d.isEmpty() && tag == null && kids.size == 1) return kids[0]
        return Box(kids, look, p, s, q, d, tag = tag)
    }
    private fun english(at: At): Boolean { val l = at.item.text("language"); return if (l.isNotEmpty()) l.lowercase().startsWith("en") else words.lang.lowercase().startsWith("en") }
    private fun said(n: XmlTree.Node, at: At, b: Blob, bare: Boolean = true, /** A word of the language at hand, not of the work. */ term: Boolean = false): Blob {
        var x = b; if (bare && n["strip-periods"] == "true") x = CslText.bare(x)
        x = CslText.cased(x, n["text-case"], term || english(at)); return box(n, listOf(x))
    }

    private fun children(n: XmlTree.Node, at: At): List<R> { val out = ArrayList<R>(); for (c in n.children) if (c.local == "choose") choose(c, at)?.let { out += children(it, at) } else out += write(c, at); return out }
    private fun joined(l: List<R>, delimiter: String): Blob? {
        val b = l.mapNotNull { it.blob }.filter { !CslText.blank(it) }; if (b.isEmpty()) return null
        if (b.size == 1) return b[0]
        val out = ArrayList<Blob>(); for ((i, x) in b.withIndex()) { if (i > 0 && delimiter.isNotEmpty()) out += Lit(delimiter); out += x }
        return Box(out)
    }

    private fun write(n: XmlTree.Node, at: At): R = when (n.local) {
        "text" -> text(n, at); "group" -> group(n, at); "names" -> names(n, at, at.parent); "date" -> date(n, at); "number" -> number(n, at); "label" -> label(n, at)
        "choose" -> { val l = choose(n, at)?.let { children(it, at) } ?: emptyList(); R(joined(l, ""), l.any { it.called }, l.any { it.got }) }
        else -> R(null, false, false)
    }

    private fun group(n: XmlTree.Node, at: At): R {
        val l = children(n, at); val called = l.any { it.called }; val got = l.any { it.got }
        if (called && !got) return R(null, true, false)
        val b = joined(l, n["delimiter"].orEmpty()) ?: return R(null, called, false)
        // something said in a group counts for the group around it, as a field does
        return R(box(n, listOf(b)), called, true)
    }

    private fun text(n: XmlTree.Node, at: At): R {
        n["macro"]?.let { m ->
            val l = children(style.macros[m] ?: return R(null, false, false), at); val called = l.any { it.called }; if (called && l.none { it.got }) return R(null, true, false); val b = joined(l, "") ?: return R(null, called, false)
            return R(said(n, at, b), called, true)
        }
        n["term"]?.let { t -> val w = words.term(t, n["form"] ?: "long", n["plural"] == "true") ?: return R(null, false, false); return R(if (w.isEmpty()) null else said(n, at, Lit(w), term = true), false, false) }
        n["value"]?.let { return R(if (it.isEmpty()) null else said(n, at, Lit(it)), false, false) }
        val v = n["variable"] ?: return R(null, false, false)
        if (v in at.gone || at.said?.contains(v) == true) return R(null, true, false)
        val b: Blob? = when (v) {
            "citation-number" -> if (at.number > 0) Lit(if (at.sorting != null) at.number.toString().padStart(8, '0') else at.number.toString()) else null
            "year-suffix" -> if (at.state.letter.isEmpty()) null else Lit(at.state.letter)
            "locator" -> at.cite.locator.takeIf { it.isNotBlank() && at.area == Area.CITATION }?.let { if (at.cite.label.let { l -> l == "page" || l.isEmpty() }) Lit(range(it)) else Lit(dashes(it)) }
            "first-reference-note-number" -> if (at.position > 0 && at.firstNote > 0) Lit("${at.firstNote}") else null
            "page" -> at.item.text("page").ifEmpty { null }?.let { Lit(range(it)) }
            "citation-label" -> Lit(at.item.text("citation-label").ifEmpty { trigraph(at.item) })
            "DOI", "URL" -> at.item.text(v).ifEmpty { null }?.let { Lit(it, true) }
            else -> at.item.text(v, n["form"] == "short").ifEmpty { null }?.let { if (v in NUMBERS && CslNumbers.isNumeric(it)) Lit(dashes(it)) else CslText.field(it) }
        }
        // slanted Han, kana and Hangul are no one's italics
        if (b is Lit && n["font-style"] == "italic" && CslNames.eastern(b.text) && b.text.none { it.isLetter() && it.code < 0x2E80 }) { at.said?.add(v); return R(said(XmlTree.Node(n.name, n.attrs - "font-style", n.line), at, b), true, true) }
        // a letter that is not needed is no empty field: what stands around it is still said
        if (b == null || CslText.blank(b)) return R(null, v != "year-suffix", false)
        at.said?.add(v)
        return R(said(n, at, b), true, true)
    }

    private fun trigraph(i: CslItem): String { val a = i.names("author"); val y = i.date("issued")?.from?.firstOrNull()?.let { (it % 100).toString().padStart(2, '0') } ?: ""
        return when (a.size) { 0 -> i.text("title").filter { it.isLetter() }.take(4); 1 -> a[0].family.take(4); in 2..3 -> a.joinToString("") { it.family.take(2) }.take(4); else -> a.take(4).joinToString("") { it.family.take(1) } } + y }

    private fun dashes(s: String) = if (Regex("""\d\s*[-–]\s*\d""").containsMatchIn(s)) Regex("""(?<=\d)\s*[-–]\s*(?=\d)""").replace(s, words.term("page-range-delimiter") ?: "–") else s
    private fun range(s: String): String = CslNumbers.pages(s, pages, words.term("page-range-delimiter") ?: "–")

    private fun number(n: XmlTree.Node, at: At): R {
        val v = n["variable"]!!; if (v in at.gone) return R(null, true, false)
        at.said?.add(v)
        val raw = when (v) { "citation-number" -> if (at.number > 0) at.number.toString() else ""; "locator" -> if (at.area == Area.CITATION) at.cite.locator else ""; "page" -> range(at.item.text("page")); else -> at.item.text(v) }
        if (raw.isBlank()) return R(null, true, false)
        val form = n["form"] ?: "numeric"
        if (!CslNumbers.isNumeric(raw)) return R(said(n, at, CslText.field(raw)), true, true)
        val gender = words.gender(if (v == "locator") at.cite.label else v)
        val t = CslNumbers.each(raw, words.term("page-range-delimiter") ?: "–") { when (form) { "ordinal" -> words.ordinal(it, gender); "long-ordinal" -> words.longOrdinal(it, gender); "roman" -> CslNumbers.roman(it); else -> "$it" } }
        return R(said(n, at, Lit(t)), true, true)
    }

    private fun label(n: XmlTree.Node, at: At): R {
        val v = n["variable"] ?: return R(null, false, false)
        val value = if (v == "locator") (if (at.area == Area.CITATION) at.cite.locator else "") else if (v in at.gone) "" else at.item.text(v); if (value.isBlank() && v == "locator") return R(null, false, false)
        val term = if (v == "locator") at.cite.label.ifEmpty { "page" } else v
        val many = when (n["plural"]) { "always" -> true; "never" -> false; else -> if (v == "number-of-pages" || v == "number-of-volumes") (Regex("\\d+").find(value)?.value?.toIntOrNull() ?: 0) != 1 else (v == "locator" || CslNumbers.isNumeric(value)) && CslNumbers.several(value) }
        val w = words.term(term, n["form"] ?: "long", many) ?: words.term(term.replace('-', ' '), n["form"] ?: "long", many); if (w.isNullOrEmpty()) return R(null, false, false)
        return R(said(n, at, Lit(w), term = true), false, false)
    }

    // ── choosing ─────────────────────────────────────────────────────────

    private fun choose(n: XmlTree.Node, at: At): XmlTree.Node? { for (b in n.children) if (b.local == "else" || holds(b, at)) return b; return null }
    private fun holds(b: XmlTree.Node, at: At): Boolean {
        val match = b["match"] ?: "all"; var any = false; var all = true
        fun t(x: Boolean) { if (x) any = true else all = false }
        for ((k, vs) in b.attrs) {
            if (k == "match") continue
            // a work has one kind and a place one name: several of them are meant as "one of these"
            if (k == "type") { t(at.item.type in vs.split(' ')); continue }
            for (v in vs.split(' ')) if (v.isNotEmpty()) when (k) {
                "variable" -> t(when (v) { "locator" -> at.area == Area.CITATION && at.cite.locator.isNotBlank(); "citation-number" -> at.number > 0; "year-suffix" -> at.state.letter.isNotEmpty(); "first-reference-note-number" -> at.firstNote > 0 && at.position > 0; else -> at.item.has(v) })
                "is-numeric" -> t((if (v == "locator") at.cite.locator else if (v == "citation-number") "${at.number}" else at.item.text(v)).let { it.isNotBlank() && CslNumbers.isNumeric(it) })
                "is-uncertain-date" -> t(at.item.date(v)?.circa == true)
                "locator" -> t(at.area == Area.CITATION && at.cite.locator.isNotBlank() && at.cite.label.ifEmpty { "page" }.let { it == v || it.replace(' ', '-') == v })
                "position" -> t(at.area == Area.CITATION && when (v) { "first" -> at.position == 0; "subsequent" -> at.position >= 1; "ibid" -> at.position >= 2; "ibid-with-locator" -> at.position == 3; "near-note" -> at.near; "far-note" -> at.position >= 1 && !at.near; else -> false })
                "disambiguate" -> t(at.state.flag == (v == "true"))
                else -> {}
            }
        }
        return when (match) { "any" -> any; "none" -> !any; else -> all }
    }

    // ── names ────────────────────────────────────────────────────────────

    private fun names(n: XmlTree.Node, at: At, parent: XmlTree.Node? = null): R {
        val vars = n["variable"].orEmpty().split(' ').filter { it.isNotEmpty() }
        val nameNode = n.child("name") ?: parent?.child("name"); val etal = n.child("et-al") ?: parent?.child("et-al")
        val from = if (n.child("name") == null && n.child("label") == null && parent != null) parent else n
        val lists = vars.filter { it !in at.gone }.map { it to at.item.names(it) }.filter { it.second.isNotEmpty() }
        val mine = at.first
        val counts = nameNode?.get("form") == "count" || inherited(at, nameNode, "form", "name-form") == "count"
        at.said?.addAll(lists.map { it.first })
        if (lists.isEmpty()) {
            val sub = n.child("substitute")
            for (c in if (sub == null) emptyList() else inTurn(sub, at)) {
                val outer = at.parent; val heard = at.said; val said = HashSet<String>(); at.parent = n; at.said = said
                val r = write(c, at); at.parent = outer; at.said = heard; heard?.addAll(said)
                if (at.hidden) return R(null, true, false)
                if (r.blob != null && !CslText.blank(r.blob)) {
                    // what stands in for the name is not said again
                    at.gone += said
                    if (mine && at.names == null) { at.first = false; val t = CslText.finish(r.blob, marks).text; at.names = listOf(t); at.namesText = t
                        if (at.hideNames) { at.hidden = true; return R(null, true, false) }
                        if (at.area == Area.LIST && at.before != null && at.substitute != null && at.before == at.names) return R(box(n, listOf(Lit(at.substitute!!))), true, true) }
                    return R(box(n, listOf(r.blob)), true, true)
                }
            }
            return R(if (counts) Lit("0") else null, true, false)
        }
        if (counts) { var k = 0; for ((_, l) in lists) k += cut(l, at, nameNode, mine, vars.size).let { (a, b) -> a.size + if (b) 0 else 0 }; return R(Lit("$k"), true, true) }
        // the same people as editors and as translators are said once, where the language has a word for that
        val ed = lists.firstOrNull { it.first == "editor" }; val tr = lists.firstOrNull { it.first == "translator" }
        val both = if (ed != null && tr != null && ed.second.map { it.key } == tr.second.map { it.key } && words.term("editortranslator") != null) "editortranslator" else null
        val outs = ArrayList<Blob>(); val keys = ArrayList<String>(); val shown = ArrayList<Shown>()
        for ((v, l) in lists) {
            if (both != null && v == "translator") continue
            val (b, k) = people(l, at, nameNode, etal, mine && outs.isEmpty(), shown)
            val parts = ArrayList<Blob>(); var nameDone = false
            for (c in from.children) when (c.local) {
                "name" -> { parts += b; nameDone = true }
                "label" -> {
                    val many = when (c["plural"]) { "always" -> true; "never" -> false; else -> l.size > 1 }
                    val w = words.term(if (both != null) both else v, c["form"] ?: "long", many)
                    if (!w.isNullOrEmpty() && at.sorting == null) { if (!nameDone && from.child("name") == null) { parts += b; nameDone = true }; parts += said(c, at, Lit(w), term = true) }
                }
            }
            if (!nameDone) parts.add(0, b)
            outs += if (parts.size == 1) parts[0] else Box(parts); keys += k
            if (mine && parts.size > 1) keys += "|" + from.child("label")?.get("form")
        }
        val delimiter = n["delimiter"] ?: parent?.get("delimiter") ?: inherited(at, null, "", "names-delimiter") ?: ""
        val b = joined(outs.map { R(it, true, true) }, delimiter) ?: return R(null, true, false)
        if (mine) {
            at.first = false; at.names = keys; at.shown = shown; at.namesText = CslText.finish(b, marks).text
            if (at.hideNames) { at.hidden = true; return R(null, true, false) }
        }
        return R(box(n, listOf(b)), true, true)
    }
    /** What stands in [n], one after the other, the choices made. */
    private fun inTurn(n: XmlTree.Node, at: At): List<XmlTree.Node> = n.children.flatMap { c -> if (c.local == "choose") choose(c, at)?.let { inTurn(it, at) } ?: emptyList() else listOf(c) }

    /** How many of [l] are said, and whether "et al." follows. */
    private fun cut(l: List<CslName>, at: At, name: XmlTree.Node?, mine: Boolean, sets: Int): Pair<List<CslName>, Boolean> {
        val sort = at.sorting
        fun num(k: String, own: String = k) = (own.let { sort?.get(it) } ?: inherited(at, name, k))?.toIntOrNull()
        var min = num("et-al-min", "names-min"); var use = num("et-al-use-first", "names-use-first")
        if (at.position > 0 && sort == null) { num("et-al-subsequent-min", "-")?.let { min = it }; num("et-al-subsequent-use-first", "-")?.let { use = it } }
        if (min == null || use == null || l.size < min!!) return l to false
        var k = use!!; k += at.state.more
        if (k >= l.size) return l to false
        return l.take(k) to true
    }

    private fun people(l: List<CslName>, at: At, name: XmlTree.Node?, etal: XmlTree.Node?, mine: Boolean, shown: MutableList<Shown>): Pair<Blob, List<String>> {
        val (some, more) = cut(l, at, name, mine, 1)
        val form = name?.get("form") ?: inherited(at, null, "", "name-form") ?: "long"
        val delimiter = inherited(at, name, "delimiter", "name-delimiter") ?: ", "
        val and = inherited(at, name, "and")?.let { if (it == "text") words.term("and") ?: "and" else if (it == "symbol") words.symbol("and") ?: "&" else null }
        val order = if (at.sorting != null) "all" else inherited(at, name, "name-as-sort-order")
        val last = inherited(at, name, "delimiter-precedes-last") ?: "contextual"; val preal = inherited(at, name, "delimiter-precedes-et-al") ?: "contextual"
        val useLast = inherited(at, name, "et-al-use-last") == "true"
        val blobs = ArrayList<Blob>(); val keys = ArrayList<String>(); val turned = ArrayList<Boolean>()
        fun one(p: CslName, i: Int): Blob { val inv = order == "all" || order == "first" && i == 0; turned += inv && !p.whole && form != "short"; return one(p, at, name, form, inv, i, shown, mine) }
        for ((i, p) in some.withIndex()) { val b = one(p, i); blobs += b; keys += CslText.finish(b, marks).text }
        // the line for names that come again
        val before = at.before; val line = at.substitute
        var whole: Blob? = null
        if (mine && before != null && line != null && at.area == Area.LIST) {
            val rule = list?.get("subsequent-author-substitute-rule") ?: "complete-all"; val same = before == keys + (if (more) listOf("…") else emptyList())
            when (rule) {
                "complete-all" -> if (same) whole = Lit(line)
                "complete-each" -> if (same) for (i in blobs.indices) blobs[i] = Lit(line)
                "partial-each" -> for (i in blobs.indices) { if (before.getOrNull(i) == keys[i]) blobs[i] = Lit(line) else break }
                "partial-first" -> if (before.firstOrNull() == keys.firstOrNull()) blobs[0] = Lit(line)
            }
        }
        val out = ArrayList<Blob>()
        val n = blobs.size
        for ((i, b) in blobs.withIndex()) {
            if (i > 0) {
                if (i == n - 1 && !more && and != null) {
                    val comma = when (last) { "always" -> true; "never" -> false; "after-inverted-name" -> turned[i - 1]; else -> n > 2 && !CslNames.eastern(and) }
                    // Japanese, Chinese and Korean words join without a space
                    val tight = CslNames.eastern(and); out += Lit(if (comma) delimiter.trimEnd() + " " else if (tight) "" else " "); out += Lit(if (tight) and else "$and ")
                } else out += Lit(delimiter)
            }
            out += b
        }
        if (more && at.sorting != null) keys += "" else if (more) {
            if (useLast && l.size > some.size + 1) { out += Lit(delimiter); out += Lit("… "); out += one(l.last(), l.lastIndex) }
            else if (n > 0) {
                val w = words.term(etal?.get("term") ?: "et-al")
                if (!w.isNullOrEmpty()) { val comma = when (preal) { "always" -> true; "never" -> false; "after-inverted-name" -> turned[n - 1]; else -> n > 1 }; out += Lit(if (comma) delimiter.trimEnd() + " " else if (CslNames.eastern(w)) "" else " "); out += if (etal == null) Lit(w) else said(etal, at, Lit(w)) }
            }
            keys += "…"
        }
        val b = whole ?: Box(out)
        return (if (name == null) b else box(name, listOf(b)).let { x -> if (x is Box && x !== b && name["delimiter"] != null) x else x }) to keys
    }

    /** One name. [turned]: family first. */
    private fun one(p: CslName, at: At, n: XmlTree.Node?, form: String, turned: Boolean, i: Int, shown: MutableList<Shown>, mine: Boolean): Blob {
        val fam = n?.all("name-part")?.firstOrNull { it["name"] == "family" }; val giv = n?.all("name-part")?.firstOrNull { it["name"] == "given" }
        fun part(x: XmlTree.Node?, s: String): Blob { val f = CslText.field(s); if (x == null) return f; return said(x, at, f) }
        if (p.whole) return part(fam, p.family)
        val suffix = if (inherited(at, n, "initialize-with") == "") p.suffix.replace(".", "") else p.suffix
        val ndp = p.before; val sep = if (at.sorting != null) " " else inherited(at, n, "sort-separator") ?: ", "
        fun tied(a: String, b: String) = if (a.isEmpty()) b else if (a.last() in " '’-–") a + b else "$a $b"
        val withInitials = inherited(at, n, "initialize-with"); val initialize = inherited(at, n, "initialize") != "false"
        var level = at.state.given[i] ?: 0; if (mine) level = maxOf(level, raised[p.key + "|" + i.coerceAtMost(1)] ?: raised[p.key] ?: 0)
        if (at.area == Area.LIST || at.sorting != null) level = 0
        val given = when { p.given.isEmpty() -> ""; withInitials != null && level < 2 -> CslNames.initials(p.given, withInitials, hyphen, initialize); else -> p.given }
        if (form == "short" && level == 0 || (p.given.isEmpty() && form == "short")) {
            val s = tied(ndp, p.family); if (mine) shown += Shown(p, s, withInitials != null)
            return if (at.sorting != null && demote != "never") part(fam, p.family) else part(fam, s)
        }
        if (mine) shown += Shown(p, tied(ndp, p.family) + "|" + given, withInitials != null)
        if (CslNames.eastern(p.family + p.given)) return Box(listOf(part(fam, p.family), part(giv, if (p.given.any { it.code > 0x2E80 }) p.given else " " + p.given)))
        val out = ArrayList<Blob>()
        if (turned) {
            val late = demote == "display-and-sort" || demote == "sort-only" && at.sorting != null
            out += part(fam, if (late) p.family else tied(ndp, p.family))
            val g = listOf(given, p.dropping, if (late) ndp else "").filter { it.isNotEmpty() }.joinToString(" ")
            if (g.isNotEmpty()) { out += Lit(sep); out += part(giv, g) }
            if (p.suffix.isNotEmpty()) { out += Lit(sep); out += Lit(suffix) }
        } else {
            val g = listOf(given, p.dropping).filter { it.isNotEmpty() }.joinToString(" ")
            if (g.isNotEmpty()) { out += part(giv, g); if (!g.endsWith("’") && !g.endsWith("'")) out += Lit(" ") }
            out += part(fam, tied(ndp, p.family))
            if (p.suffix.isNotEmpty()) out += Lit((if (p.comma) ", " else " ") + suffix)
        }
        return Box(out)
    }
    /** Names said with more of themselves throughout the document, because another reads the same without it. */
    private var raised: Map<String, Int> = emptyMap()

    // ── dates ────────────────────────────────────────────────────────────

    private fun date(n: XmlTree.Node, at: At): R {
        val v = n["variable"]!!; if (v in at.gone) return R(null, true, false)
        val d = at.item.date(v) ?: return R(null, true, false)
        at.said?.add(v)
        if (at.sorting != null) return R(Lit(d.sortable(n["date-parts"])), true, true)
        // words for a date stand where its year would
        if (d.from.isEmpty()) return if (d.literal.isEmpty() || n["form"] == null && n.all("date-part").let { p -> p.isNotEmpty() && p.none { it["name"] == "year" } }) R(null, true, false) else R(said(n, at, Box(listOfNotNull(CslText.field(d.literal), letter(at, true)))), true, true)
        val form = n["form"]; val loc = form?.let { words.date(it) }
        val delimiter = n["delimiter"] ?: loc?.get("delimiter") ?: ""
        var parts = if (loc != null) loc.all("date-part").map { p -> n.all("date-part").firstOrNull { it["name"] == p["name"] }?.let { o -> XmlTree.Node("date-part", p.attrs + o.attrs.filterKeys { k -> k != "prefix" && k != "suffix" }, o.line) } ?: p } else n.all("date-part")
        if (loc != null) { val want = (n["date-parts"] ?: "year-month-day").split('-'); parts = parts.filter { it["name"] in want } }
        if (at.hideYear) return R(null, true, false)
        val b = span(parts, d, delimiter, at) ?: return R(null, true, false)
        return R(said(n, at, b), true, true)
    }
    private fun letter(at: At, year: Boolean): Blob? { if (!year || at.dated || at.state.letter.isEmpty() || "year-suffix" in style.uses) return null; at.dated = true; return Lit(at.state.letter) }

    private fun span(parts: List<XmlTree.Node>, d: CslDay, delimiter: String, at: At): Blob? {
        fun has(p: XmlTree.Node, x: List<Int>) = when (p["name"]) { "year" -> x.isNotEmpty() && x[0] != 0; "month" -> x.size > 1 && x[1] > 0; else -> x.size > 2 && x[2] > 0 }
        val use = parts.filter { has(it, d.from) || d.to != null && has(it, d.to) }
        if (use.isEmpty()) return null
        val to = d.to
        fun row(ps: List<XmlTree.Node>, x: List<Int>, headless: Boolean = false, tailless: Boolean = false): List<Blob> = ps.filter { has(it, x) }.let { l -> l.mapIndexedNotNull { i, p -> part(p, x, at, pre = !(headless && i == 0), post = !(tailless && i == l.lastIndex)) } }
        fun tie(l: List<Blob>): Blob? = joined(l.map { R(it, true, true) }, delimiter)
        if (to == null) return tie(row(use, d.from))
        val rank = mapOf("year" to 0, "month" to 1, "day" to 2)
        val shown = use.map { it["name"] }
        val differ = listOf("year", "month", "day").firstOrNull { k -> k in shown && d.from.getOrNull(rank.getValue(k)).let { if (it == 0) null else it } != to.getOrNull(rank.getValue(k)).let { if (it == 0) null else it } } ?: return tie(row(use, d.from))
        val twice = use.filter { rank.getValue(it["name"]!!) >= rank.getValue(differ) }
        val a = use.indexOf(twice.first()); val z = use.indexOf(twice.last())
        val dash = twice.firstOrNull { it["name"] == differ }?.get("range-delimiter") ?: "–"
        val one = row(use.subList(a, z + 1), d.from, tailless = true); val two = row(use.subList(a, z + 1), to, headless = true)
        val mid = Box(listOfNotNull(tie(one), Lit(dash), tie(two)))
        return tie(row(use.take(a), d.from) + mid + row(use.drop(z + 1), d.from))
    }
    private fun part(p: XmlTree.Node, x: List<Int>, at: At, pre: Boolean, post: Boolean): Blob? {
        val form = p["form"]
        val t: String = when (p["name"]) {
            "year" -> { val y = x[0]; (if (form == "short") (kotlin.math.abs(y) % 100).toString().padStart(2, '0') else if (y < 0) "${-y}" + (words.term("bc") ?: "BC") else if (y < 1000) "$y" + (words.term("ad") ?: "AD") else "$y") }
            "month" -> { val m = x[1]
                if (m > 12) { val s = if (m in 13..16) m - 12 else if (m in 21..24) m - 20 else return null; words.term("season-0$s") ?: return null }
                else when (form ?: "long") { "numeric" -> "$m"; "numeric-leading-zeros" -> m.toString().padStart(2, '0'); else -> words.term("month-" + m.toString().padStart(2, '0'), form ?: "long") ?: "$m" } }
            else -> { val day = x[2]; when (form) { "numeric-leading-zeros" -> day.toString().padStart(2, '0'); "ordinal" -> if (day > 1 && words.option("limit-day-ordinals-to-day-1")) "$day" else words.ordinal(day, words.gender("month-" + x[1].toString().padStart(2, '0'))); else -> "$day" } }
        }
        val q = if (pre && post) p else XmlTree.Node("date-part", p.attrs - listOfNotNull(if (pre) null else "prefix", if (post) null else "suffix").toSet(), p.line)
        val l = if (p["name"] == "year") letter(at, true) else null
        val b = said(q, at, Lit(t)); if (l == null) return b
        return if (b is Box) Box(listOf(Lit(t), l), b.look, b.prefix, b.suffix, b.quotes, b.display) else Box(listOf(b, l))
    }

    // ── one work in a citation, or in the list ───────────────────────────

    private fun layout(part: XmlTree.Node, at: At): Blob? = joined(children(part.child("layout")!!, at), part.child("layout")!!["delimiter"].takeIf { false } ?: "")
    /** [at]'s letter was to be said after a year and no year was there: it stands at the end. */
    private fun cite(at: At): Blob? = layout(citation!!, at)

    /** A work as it is told from others: the citation without a page, at its first mention. */
    private fun plain(id: String, s: State): Pair<String, At> {
        val at = At(item(id)!!, CslCite(id), Area.CITATION, s, number = 0)
        // a style that says the number in the text has nothing to tell apart
        val t = CslText.finish(cite(at), marks).text; return t to at
    }

    private val addNames = citation?.get("disambiguate-add-names") == "true"; private val addGiven = citation?.get("disambiguate-add-givenname") == "true"
    private val addLetter = citation?.get("disambiguate-add-year-suffix") == "true"; private val rule = citation?.get("givenname-disambiguation-rule") ?: "by-cite"
    private fun flagged(n: XmlTree.Node): Boolean = n["disambiguate"] != null || n.children.any { flagged(it) }
    private val flags: Boolean by lazy { flagged(style.root) }

    /** What has to be added to each of [ids] so that no two read alike; [order] is the list's, which the letters follow. */
    private fun apart(ids: List<String>, order: List<String>): Map<String, State> {
        raised = emptyMap()
        val out = HashMap<String, State>(); if (citation == null) return out
        if (addGiven && rule != "by-cite") {
            // the same wherever the name stands
            val seen = LinkedHashMap<String, LinkedHashMap<String, Shown>>()
            for (id in ids) { val l = plain(id, none).second.shown; for ((i, x) in (if (rule.startsWith("primary")) l.take(1) else l).withIndex()) seen.getOrPut(x.short.substringBefore('|')) { LinkedHashMap() }[x.name.key] = x }
            val up = HashMap<String, Int>(); val only = rule.startsWith("primary")
            for (g in seen.values) if (g.size > 1) for (x in g.values) {
                val mine = CslNames.initials(x.name.given, ".", true, true); val alone = x.initials && g.values.none { it !== x && CslNames.initials(it.name.given, ".", true, true) == mine }
                val level = if (alone) 1 else if (rule.endsWith("with-initials")) 0 else 2
                if (x.name.given.isNotEmpty()) up[if (only) x.name.key + "|0" else x.name.key] = level
            }
            raised = up
        }
        fun groups(l: Collection<String>): List<List<String>> = l.groupBy { plain(it, out[it] ?: none).first }.values.filter { it.size > 1 }
        var left = groups(ids)
        if (addNames || addGiven && rule == "by-cite") {
            for (g in left) names(g, out)
            left = groups(left.flatten())
        }
        if (flags && left.isNotEmpty()) {
            for (g in left) { val was = plain(g[0], out[g[0]] ?: none).first; if (g.any { plain(it, (out[it] ?: none).with(flag = true)).first != was }) for (i in g) out[i] = (out[i] ?: none).with(flag = true) }
            left = groups(left.flatten())
        }
        if (addLetter) { val place = order.withIndex().associate { it.value to it.index }
            for (g in left) for ((k, i) in g.sortedBy { place[it] ?: Int.MAX_VALUE }.withIndex()) out[i] = (out[i] ?: none).with(letter = CslNumbers.letters(k)) }
        return out
    }

    /** Names, and given names, added to the works of one group as far as they tell them apart. */
    private fun names(g: List<String>, out: HashMap<String, State>) {
        var open = g
        val most = g.maxOf { i -> item(i)!!.let { x -> plain(i, none).second.shown.size.let { s -> maxOf(x.firstNames(style.uses).size - s, 0) } } }
        val start = g.associateWith { out[it] ?: none }
        fun split(s: Map<String, State>): Map<String, List<String>> = s.keys.groupBy { plain(it, s.getValue(it)).first }
        var states: Map<String, State> = start
        var parts = split(states).values.toList()
        // by how much each step helps: given names of what is shown, then one more name, and its given name
        val byCite = addGiven && rule == "by-cite"
        for (extra in 0..(if (addNames) most else 0)) {
            if (open.isEmpty()) break
            var trial = open.associateWith { i -> states.getValue(i).with(more = extra) }
            val now = split(trial).values
            if (extra > 0 && now.size > 1) { states = states + trial }
            var still = now.filter { it.size > 1 }.flatten()
            if (byCite && still.isNotEmpty()) {
                val shownMost = still.maxOf { plain(it, trial.getValue(it)).second.shown.size }
                for (at in 0 until shownMost) for (level in 1..2) {
                    if (still.isEmpty()) break
                    val next = trial + still.associateWith { i -> val s = trial.getValue(i); s.with(given = s.given + (at to maxOf(level, s.given[at] ?: 0))) }
                    val was = split(trial.filterKeys { it in still }).values.size; val is1 = split(next.filterKeys { it in still }).values.size
                    if (is1 > was) { trial = next; states = states + trial.filterKeys { it in still }; still = split(trial).values.filter { it.size > 1 }.flatten() }
                }
            }
            open = still
        }
        for ((k, v) in states) if (v !== start[k]) out[k] = v
    }

    // ── order ────────────────────────────────────────────────────────────

    private class Key(val text: String?, val number: Double?, val down: Boolean)
    private fun keys(part: XmlTree.Node?, at: () -> At): List<Key> = part?.child("sort")?.children.orEmpty().filter { it.local == "key" }.map { k ->
        val a = at(); a.sorting = k; val down = k["sort"] == "descending"
        val v = k["variable"]
        val t: String? = when {
            v == null -> joined(children(style.macros.getValue(k["macro"]!!), a), "")?.let { CslText.finish(it, marks).text }
            v == "citation-number" -> return@map Key(null, a.number.toDouble(), down)
            a.item.names(v).isNotEmpty() -> { val l = a.item.names(v); val (some, _) = cut(l, a, null, true, 1); some.joinToString(" ") { p -> if (p.whole) p.family else if (demote == "never") listOf(p.before, p.family, p.given, p.dropping, p.suffix).filter { it.isNotEmpty() }.joinToString(" ") else listOf(p.family, p.given, p.dropping, p.before, p.suffix).filter { it.isNotEmpty() }.joinToString(" ") } }
            a.item.date(v) != null -> a.item.date(v)!!.sortable(null)
            else -> a.item.text(v).let { x -> if (v in NUMBERS && x.toIntOrNull() != null) return@map Key(null, x.toDouble(), down) else x }
        }
        Key(t?.ifEmpty { null }?.let { CslText.plain(it) }, null, down)
    }
    private fun compare(a: List<Key>, b: List<Key>): Int {
        for (i in a.indices) {
            val x = a[i]; val y = b[i]; val ex = x.text == null && x.number == null; val ey = y.text == null && y.number == null
            if (ex && ey) continue
            // what is missing stands last, whichever way the rest runs
            if (ex) return 1; if (ey) return -1
            val c = if (x.number != null && y.number != null) x.number.compareTo(y.number) else CslText.collate(x.text ?: CslNumbers.plain(x.number!!), y.text ?: CslNumbers.plain(y.number!!))
            if (c != 0) return if (x.down) -c else c
        }
        return 0
    }

    // ── the whole document ───────────────────────────────────────────────

    /** [clusters] in the order of the document, and [also]: works in the list that are cited nowhere. A work nobody has is left out. */
    fun write(clusters: List<CslCluster>, also: List<String> = emptyList(), /** Numbers works already have, and keep. */ given: Map<String, Int> = emptyMap()): CslWritten {
        val cited = LinkedHashSet<String>(); for (c in clusters) for (x in c.cites) if (item(x.id) != null) cited += x.id; for (i in also) if (item(i) != null) cited += i
        val ids = cited.toList(); val first = ids.withIndex().associate { it.value to it.index + 1 }
        raised = emptyMap()
        // the list's order first: numbers and letters follow it
        val sorted = if (list?.child("sort") == null) ids else { val k = ids.associateWith { i -> keys(list) { At(item(i)!!, CslCite(i), Area.LIST, none, first.getValue(i)) } }; ids.sortedWith { a, b -> compare(k.getValue(a), k.getValue(b)).let { if (it != 0) it else first.getValue(a) - first.getValue(b) } } }
        val down = list?.child("sort")?.children?.any { it["variable"] == "citation-number" && it["sort"] == "descending" } == true
        val number = sorted.withIndex().associate { (i, id) -> id to (given[id] ?: if (down) sorted.size - i else i + 1) }
        val apart = apart(ids, sorted); val place = sorted.withIndex().associate { it.value to it.index }
        val out = ArrayList<Rich>(); val firstNote = HashMap<String, Int>(); val lastNote = HashMap<String, Int>(); var before: List<CslCite>? = null
        val distance = citation?.get("near-note-distance")?.toIntOrNull() ?: 5
        for ((k, c) in clusters.withIndex()) {
            val cites = c.cites.filter { item(it.id) != null }; val note = if (c.note > 0) c.note else k + 1
            val ats = ArrayList<At>(); var prev: CslCite? = null
            val ordered = if (citation?.child("sort") == null || cites.size < 2) cites else { val key = cites.associateWith { x -> keys(citation) { At(item(x.id)!!, x, Area.CITATION, apart[x.id] ?: none, number.getValue(x.id)) } }; cites.sortedWith { a, b -> compare(key.getValue(a), key.getValue(b)).let { if (it != 0) it else place.getValue(a.id) - place.getValue(b.id) } } }
            for ((i, x) in ordered.withIndex()) {
                val was = if (i > 0) prev else before?.takeIf { it.isNotEmpty() && it.all { y -> y.id == x.id } }?.last()
                val position = when {
                    x.id !in firstNote && ordered.take(i).none { it.id == x.id } -> 0
                    was?.id == x.id -> if (x.locator.isBlank()) (if (was.locator.isBlank()) 2 else 1) else if (was.locator == x.locator && was.label == x.label) 2 else 3
                    else -> 1
                }
                ats += At(item(x.id)!!, x, Area.CITATION, apart[x.id] ?: none, number.getValue(x.id), position, near = position > 0 && lastNote[x.id].let { it != null && note - it <= distance }, firstNote = firstNote[x.id] ?: 0)
                prev = x
            }
            out += cluster(ats)
            for (x in ordered) { firstNote.getOrPut(x.id) { note }; lastNote[x.id] = note }
            before = ordered
        }
        return CslWritten(out, entries(if (given.isEmpty() || list?.child("sort") != null) sorted else sorted.sortedBy { number.getValue(it) }, number, apart), number, apart.mapValues { it.value.letter }.filterValues { it.isNotEmpty() })
    }

    private fun again(a: At) = At(a.item, a.cite, a.area, a.state, a.number, a.position, a.near, a.firstNote)
    private fun prefixed(s: String) = if (s.isBlank()) "" else if (s.last().let { it.isLetterOrDigit() || it in ".,;:!?)" }) "$s " else s
    private fun suffixed(s: String) = if (s.isBlank()) "" else if (s[0].isLetterOrDigit() || s[0] == '(') " $s" else s

    private fun cluster(ats: List<At>): Rich {
        if (ats.isEmpty()) return Rich.EMPTY
        val c = citation!!; val lay = c.child("layout")!!; val collapse = c["collapse"].orEmpty(); val between = lay["delimiter"].orEmpty()
        val grouped = c["cite-group-delimiter"] ?: ", "; val afterCollapse = c["after-collapse-delimiter"] ?: between; val letters = c["year-suffix-delimiter"] ?: between
        val pieces = ArrayList<Pair<Blob?, String>>() // each with the sign before it
        var list = ats
        val blobs = HashMap<At, Blob?>()
        fun written(a: At): Blob? { if (a.cite.withoutNames) a.hideNames = true; val b = cite(a); return if (a.cite.onlyNames) Lit(a.namesText) else if (a.state.letter.isNotEmpty() && !a.dated && "year-suffix" !in style.uses && b != null) Box(listOf(b, Lit(a.state.letter))) else b }
        for (a in list) blobs[a] = written(a)
        val byName = collapse.startsWith("year") || c["cite-group-delimiter"] != null
        if (byName && list.size > 1) { val g = LinkedHashMap<String, ArrayList<At>>(); for (a in list) g.getOrPut(a.namesText.ifEmpty { "\u0000" + a.item.id }) { ArrayList() } += a; list = g.values.flatten() }
        fun wrap(a: At, b: Blob?): Blob? { if (b == null) return null; val p = prefixed(a.cite.prefix); val s = suffixed(a.cite.suffix); return if (p.isEmpty() && s.isEmpty()) b else Box(listOfNotNull(if (p.isEmpty()) null else CslText.field(p), b, if (s.isEmpty()) null else CslText.field(s))) }
        if (collapse == "citation-number") {
            var i = 0; var collapsed = false
            while (i < list.size) {
                fun bare(a: At) = a.cite.locator.isBlank() && a.cite.prefix.isBlank() && a.cite.suffix.isBlank()
                var j = i; while (j + 1 < list.size && bare(list[j]) && bare(list[j + 1]) && list[j + 1].number == list[j].number + 1) j++
                val d = if (i == 0) "" else if (collapsed) afterCollapse else between
                if (j - i >= 2) { pieces += wrap(list[i], blobs[list[i]]) to d; pieces += wrap(list[j], blobs[list[j]]) to (words.term("citation-range-delimiter") ?: "–"); collapsed = true; i = j + 1 }
                else { pieces += wrap(list[i], blobs[list[i]]) to d; collapsed = false; i++ }
            }
        } else {
            var last: At? = null; var run = 0
            var i = 0
            while (i < list.size) {
                val a = list[i]; val p = last
                val same = byName && p != null && a.namesText.isNotEmpty() && a.namesText == p.namesText && a.cite.prefix.isBlank() && !a.cite.withoutNames && !a.cite.onlyNames
                if (!same) { pieces += wrap(a, blobs[a]) to (if (p == null) "" else if (run > 0) afterCollapse else between); run = 0 }
                else if (!collapse.startsWith("year")) { pieces += wrap(a, blobs[a]) to grouped }
                else {
                    val n = again(a); n.hideNames = true
                    val year = a.item.date("issued")?.sortable(null)?.take(4); val twin = collapse.startsWith("year-suffix") && a.state.letter.isNotEmpty() && p!!.state.letter.isNotEmpty() && year == p.item.date("issued")?.sortable(null)?.take(4) && p.cite.locator.isBlank() && a.cite.locator.isBlank() && p.cite.suffix.isBlank()
                    if (twin) {
                        var j = i
                        if (collapse == "year-suffix-ranged") while (j + 1 < list.size && list[j + 1].state.letter == CslNumbers.letters(CslNumbers.unletters(list[j].state.letter) + 1) && list[j + 1].namesText == a.namesText) j++
                        val from = CslNumbers.unletters(p!!.state.letter)
                        if (j > i && CslNumbers.unletters(a.state.letter) == from + 1) { pieces += wrap(list[j], Lit(list[j].state.letter)) to (words.term("year-range-delimiter") ?: "–"); i = j } else pieces += wrap(a, Lit(a.state.letter)) to letters
                    } else pieces += wrap(a, written(n)) to grouped
                    run++
                }
                last = list[i]; i++
            }
        }
        val kids = ArrayList<Blob>(); for ((b, d) in pieces) { if (b == null || CslText.blank(b)) continue; if (kids.isNotEmpty() && d.isNotEmpty()) kids += Lit(d); kids += b }
        if (kids.isEmpty()) return Rich.EMPTY
        if (ats.all { it.cite.onlyNames }) return CslText.finish(Box(kids), marks)
        val look = HashMap<String, String>(); for (k in LOOKS) lay[k]?.let { look[k] = it }
        return CslText.finish(Box(kids, look, lay["prefix"].orEmpty(), lay["suffix"].orEmpty(), inside = true), marks)
    }

    private fun entries(ids: List<String>, number: Map<String, Int>, apart: Map<String, State>): List<CslWritten.Entry> {
        val b = list ?: return emptyList(); val lay = b.child("layout")!!; val line = b["subsequent-author-substitute"]; var before: List<String>? = null
        val look = HashMap<String, String>(); for (k in LOOKS) lay[k]?.let { look[k] = it }
        return ids.map { id ->
            val at = At(item(id)!!, CslCite(id), Area.LIST, (apart[id] ?: none).with(given = emptyMap()), number.getValue(id))
            at.before = before; at.substitute = line
            val kids = children(lay, at).mapNotNull { it.blob }; before = at.names
            var body: List<Blob> = kids
            if (b["second-field-align"] != null && kids.size > 1) body = listOf(Box(listOf(kids[0]), display = "left-margin"), Box(kids.drop(1), display = "right-inline"))
            CslWritten.Entry(id, CslText.finish(if (b["second-field-align"] != null && kids.size > 1) Box(listOf(body[0], Box(listOf(Box(kids.drop(1), look, lay["prefix"].orEmpty(), lay["suffix"].orEmpty(), inside = true)), display = "right-inline"))) else Box(body, look, lay["prefix"].orEmpty(), lay["suffix"].orEmpty(), inside = true), marks))
        }.filterNot { it.text.isEmpty }   // a style may say nothing of a kind in its list, as Chicago of dictionaries
    }

    companion object {
        private val LOOKS = listOf("font-style", "font-variant", "font-weight", "text-decoration", "vertical-align")
        internal val NUMBERS = setOf("chapter-number", "citation-number", "collection-number", "edition", "issue", "locator", "number", "number-of-pages", "number-of-volumes", "page", "page-first", "part-number", "printing-number", "section", "supplement-number", "version", "volume")
    }
}
