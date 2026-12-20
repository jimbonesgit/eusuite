package com.eumeter.eureferences

/**
 * A STYLE OF THE PERSON'S OWN, changed by plain choices: [root] is a real CSL style before and after each, so what comes
 * out is a file Zotero can install. Each choice reads how the style does it now and writes only that. "" from a choice
 * means the style does it in more than one way; nothing is touched until something is chosen.
 */
class StyleEdit(start: XmlTree.Node) {
    var root: XmlTree.Node = start; private set
    private enum class Part(val tag: String) { TEXT("citation"), LIST("bibliography") }

    private fun XmlTree.Node.with(attrs: Map<String, String> = this.attrs, children: List<XmlTree.Node> = this.children) = XmlTree.node(name, attrs, if (this.children.isEmpty()) text else "", children, line)
    private fun XmlTree.Node.set(k: String, v: String?) = with(if (v == null) attrs - k else attrs + (k to v))
    private fun deep(n: XmlTree.Node, f: (XmlTree.Node) -> XmlTree.Node?): XmlTree.Node? = f(n.with(children = n.children.mapNotNull { deep(it, f) }))
    private fun walk(n: XmlTree.Node, f: (XmlTree.Node) -> Unit) { f(n); n.children.forEach { walk(it, f) } }

    /** The macros a part of the style comes to. */
    private fun reached(p: Part, sorting: Boolean = false): Set<String> {
        val all = root.all("macro").associateBy { it["name"].orEmpty() }; val out = LinkedHashSet<String>()
        fun go(n: XmlTree.Node) { if (!sorting && n.local == "sort") return; n["macro"]?.let { m -> if (n.local != "macro" && out.add(m)) all[m]?.let(::go) }; n.children.forEach(::go) }
        root.child(p.tag)?.let(::go); return out
    }
    /** The text's macros and the list's made two sets, so that one can change without the other. */
    private fun apart() {
        val both = reached(Part.TEXT, true) intersect reached(Part.LIST, true); if (both.isEmpty()) return
        val mine = reached(Part.TEXT, true)
        fun name(m: String) = if (m in both) "$m (in the text)" else m
        fun into(n: XmlTree.Node): XmlTree.Node = n.with(if (n.local != "macro" && n["macro"] != null) n.attrs + ("macro" to name(n["macro"]!!)) else n.attrs, n.children.map(::into))
        root = root.with(children = root.children.flatMap { c -> when {
            c.local == "citation" -> listOf(into(c))
            c.local == "macro" && c["name"] in both -> listOf(c, into(c).set("name", name(c["name"]!!)))
            c.local == "macro" && c["name"] in mine -> listOf(into(c))
            else -> listOf(c) } })
    }
    private fun each(p: Part, f: (XmlTree.Node) -> Unit) { val m = reached(p); for (c in root.children) if (c.local == p.tag || c.local == "macro" && c["name"] in m) walk(c, f) }
    private fun change(p: Part, f: (XmlTree.Node) -> XmlTree.Node?) { apart(); val m = reached(p); root = root.with(children = root.children.mapNotNull { c -> if (c.local == p.tag || c.local == "macro" && c["name"] in m) deep(c, f) else c }) }
    private fun top(p: Part, f: (XmlTree.Node) -> XmlTree.Node) { root = root.with(children = root.children.map { if (it.local == p.tag) f(it) else it }) }
    private fun one(l: Collection<String>): String = l.toSet().let { if (it.size == 1) it.first() else "" }

    // ── its name ─────────────────────────────────────────────────────────

    val title: String get() = root.child("info")?.child("title")?.text?.trim().orEmpty()
    /** A style of one's own under a name and an address of its own; where it came from stays said, as its licence asks. */
    fun own(title: String, id: String, day: String) {
        val i = root.child("info") ?: return; val from = i.child("id")?.text?.trim().orEmpty(); val address = ADDRESS + id
        val kept = i.children.filter { it.local !in setOf("title", "title-short", "id", "updated") && !(it.local == "link" && it["rel"] in setOf("self", "independent-parent", "template")) }
        val links = listOf(XmlTree.node("link", linkedMapOf("href" to address, "rel" to "self"))) + (if (from.isEmpty() || from == address || from.startsWith(ADDRESS)) i.all("link").filter { it["rel"] == "template" } else listOf(XmlTree.node("link", linkedMapOf("href" to from, "rel" to "template"))))
        val info = i.with(children = listOf(XmlTree.node("title", text = title), XmlTree.node("id", text = address)) + links + kept.filter { it.local !in LATE } + XmlTree.node("updated", text = "${day}T00:00:00+00:00") + kept.filter { it.local in LATE })
        root = root.with(children = root.children.map { if (it.local == "info") info else it })
    }

    // ── how many names ───────────────────────────────────────────────────

    /** From how many names on it is cut short, and how many then stay: 0 to 0 when every name is written. */
    private fun cut(p: Part): Pair<Int, Int> {
        val t = root.child(p.tag) ?: return 0 to 0
        fun n(k: String): Int = (t[k] ?: root[k])?.toIntOrNull() ?: 0
        return n("et-al-min") to n("et-al-use-first")
    }
    private fun cut(p: Part, min: Int, first: Int) {
        val keys = listOf("et-al-min", "et-al-use-first", "et-al-use-last", "et-al-subsequent-min", "et-al-subsequent-use-first")
        change(p) { n -> if (n.local == "name" && keys.any { it in n.attrs }) n.with(n.attrs - keys) else n }
        // "every name" is said as a number no list of names comes to: left out, an outer setting would count
        top(p) { t -> t.with(t.attrs - keys + (if (min <= 0) mapOf("et-al-min" to "999", "et-al-use-first" to "998") else mapOf("et-al-min" to "$min", "et-al-use-first" to "${first.coerceIn(1, maxOf(1, min - 1))}"))) }
    }
    var namesInText: Pair<Int, Int> get() = cut(Part.TEXT).let { if (it.first > 900) 0 to 0 else it }; set(v) = cut(Part.TEXT, v.first, v.second)
    var namesInList: Pair<Int, Int> get() = cut(Part.LIST).let { if (it.first > 900) 0 to 0 else it }; set(v) = cut(Part.LIST, v.first, v.second)

    /** Before the last name: "text" (and), "symbol" (&) or "none". */
    private fun and(p: Part): String { val l = ArrayList<String>(); each(p) { if (it.local == "name" && it["form"] != "count") l += it["and"] ?: root.child(p.tag)?.get("and") ?: root["and"] ?: "none" }; return one(l) }
    private fun and(p: Part, v: String) { change(p) { if (it.local == "name") it.set("and", if (v == "none") null else v) else it }; top(p) { it.set("and", null) }; root = root.set("and", null) }
    var andInText: String get() = and(Part.TEXT); set(v) = and(Part.TEXT, v)
    var andInList: String get() = and(Part.LIST); set(v) = and(Part.LIST, v)

    /** First names in the list: "full", ". " (J. A.), "." (J.A.) or "-" (JA). */
    var firstNames: String
        get() { val l = ArrayList<String>(); each(Part.LIST) { if (it.local == "name" && it["form"] == null) l += if (it["initialize"] == "false") "full" else (it["initialize-with"] ?: root["initialize-with"]).let { w -> if (w == null) "full" else w.ifEmpty { "-" } } }; return one(l) }
        set(v) = change(Part.LIST) { if (it.local != "name") it else if (v == "full") it.with(it.attrs - "initialize-with" + ("initialize" to "false")) else it.with(it.attrs - "initialize" + ("initialize-with" to (if (v == "-") "" else v))) }

    // ── titles ───────────────────────────────────────────────────────────

    private fun title(n: XmlTree.Node) = n.local == "text" && n["variable"] == "title"
    private fun whole(n: XmlTree.Node) = n.local == "text" && n["variable"] in setOf("container-title", "collection-title")
    /** A work's own title in the list: "kept" as typed, "sentence" or "title" (Capitals on Every Main Word). */
    var capitals: String
        get() { val l = ArrayList<String>(); each(Part.LIST) { if (title(it)) l += when (it["text-case"]) { null -> "kept"; "sentence", "capitalize-first" -> "sentence"; "title" -> "title"; else -> "other" } }; return one(l) }
        set(v) = change(Part.LIST) { if (title(it)) it.set("text-case", if (v == "kept") null else v) else it }
    /** Titles of articles and chapters between quotation marks: "yes", "no", or "" where only some are. */
    var quotes: String
        get() { val l = ArrayList<String>(); each(Part.LIST) { if (title(it) && it["font-style"] != "italic") l += if (it["quotes"] == "true") "yes" else "no" }; return one(l) }
        set(v) = change(Part.LIST) { if (title(it)) it.set("quotes", if (v == "yes" && it["font-style"] != "italic") "true" else null) else it }
    /** Journals, books and other whole things in italics. */
    var italics: String
        get() { val l = ArrayList<String>(); each(Part.LIST) { if (it.local == "text" && it["variable"] == "container-title") l += if (it["font-style"] == "italic") "yes" else "no" }; return one(l) }
        set(v) {
            if (v == "yes") { change(Part.LIST) { if (whole(it) && it["variable"] == "container-title") it.set("font-style", "italic") else it }; return }
            // a title may stand slanted through the group or the macro it is written by: every such place, but never a volume's number alone
            apart(); val macros = root.all("macro").associateBy { it["name"].orEmpty() }; val known = HashMap<String, Boolean>()
            fun names(n: XmlTree.Node): Boolean = title(n) || whole(n) || n["macro"]?.takeIf { n.local != "macro" }?.let { m -> known.getOrPut(m) { known[m] = false; macros[m]?.let { names(it) } ?: false } } ?: false || n.children.any { names(it) }
            change(Part.LIST) { if (it["font-style"] != null && names(it)) it.set("font-style", null) else it }
        }

    // ── dates, addresses ─────────────────────────────────────────────────

    /** The date in the list: "whole" as each kind of work has it, or the "year" alone. The choice back to whole is made by starting again from the style it came from. */
    var dates: String
        get() { var more = false; each(Part.LIST) { if (it.local == "date" && it["variable"] == "issued" && (it["form"] != null && it["date-parts"].let { p -> p == null || p != "year" } || it["form"] == null && it.all("date-part").any { p -> p["name"] != "year" })) more = true }; return if (more) "whole" else "year" }
        set(v) { if (v == "year") change(Part.LIST) { if (it.local != "date" || it["variable"] != "issued") it else if (it["form"] != null) it.set("date-parts", "year") else it.all("date-part").filter { p -> p["name"] == "year" }.let { y -> if (y.isEmpty()) null else it.with(children = y) } } }

    private fun shown(v: String): Boolean { var s = false; each(Part.LIST) { if (it.local == "text" && it["variable"] == v) s = true }; return s }
    private fun show(v: String, on: Boolean) {
        if (!on) { change(Part.LIST) { if (it.local == "text" && it["variable"] == v) null else it }; prune(); return }
        if (shown(v)) return
        val t = XmlTree.node("text", if (v == "DOI") linkedMapOf("variable" to v, "prefix" to " https://doi.org/") else linkedMapOf("variable" to v, "prefix" to " "))
        // an address is said only where no DOI is, as styles do
        val n = if (v == "DOI") t else XmlTree.node("choose", children = listOf(XmlTree.node("if", linkedMapOf("match" to "none", "variable" to "DOI"), children = listOf(t))))
        top(Part.LIST) { b -> b.with(children = b.children.map { if (it.local == "layout") it.with(children = it.children + n) else it }) }
    }
    var doi: Boolean get() = shown("DOI"); set(v) = show("DOI", v)
    var url: Boolean get() = shown("URL"); set(v) = show("URL", v)
    /** What is left without anything in it after something was taken out: groups and conditions that say nothing. An emptied branch stays, since what follows it counts on it. */
    private fun prune() {
        var was: Int
        do { was = 0
            val empty = root.all("macro").filter { it.children.isEmpty() }.mapNotNull { it["name"] }.toSet()
            root = deep(root) { n -> if (n.local == "group" && n.children.isEmpty() || n.local == "text" && n["macro"] in empty || n.local == "choose" && n.children.all { it.children.isEmpty() }) { was++; null } else n }!!
        } while (was > 0)
    }

    // ── the list ─────────────────────────────────────────────────────────

    var hanging: Boolean get() = root.child("bibliography")?.get("hanging-indent") == "true"; set(v) = top(Part.LIST) { it.set("hanging-indent", if (v) "true" else null) }
    /** "style" as it came, "names", "year" (the newest first) or "cited" in the order of the document. */
    var order: String
        get() { val s = root.child("bibliography")?.child("sort") ?: return "cited"; return when (s.children.mapNotNull { it["variable"] }) { listOf("author", "issued", "title") -> "names"; listOf("issued", "author", "title") -> "year"; listOf("citation-number") -> "cited"; else -> "style" } }
        set(v) { if (v != "style") top(Part.LIST) { b ->
            fun k(x: String, down: Boolean = false) = XmlTree.node("key", if (down) linkedMapOf("variable" to x, "sort" to "descending") else linkedMapOf("variable" to x))
            val keys = when (v) { "names" -> listOf(k("author"), k("issued"), k("title")); "year" -> listOf(k("issued", true), k("author"), k("title")); else -> emptyList() }
            b.with(children = (if (keys.isEmpty()) emptyList() else listOf(XmlTree.node("sort", children = keys))) + b.children.filter { it.local != "sort" }) } }
    /** The same authors again: a long line for them, or their names each time. */
    var dashes: Boolean get() = root.child("bibliography")?.get("subsequent-author-substitute") != null; set(v) = top(Part.LIST) { it.with(it.attrs - "subsequent-author-substitute" - "subsequent-author-substitute-rule" + (if (v) mapOf("subsequent-author-substitute" to "———") else emptyMap())) }

    // ── numbers in the text ──────────────────────────────────────────────

    /** "SQUARE" [1], "ROUND" (1), "SUPERSCRIPT" ¹; only for a style that cites by number. */
    var numbers: String
        get() { var t = ""; root.child("citation")?.child("layout")?.let { l -> walk(l) { n -> t += n["prefix"].orEmpty() + n["suffix"].orEmpty(); if (n["vertical-align"] == "sup") t += "^" } }; return if ('^' in t) "SUPERSCRIPT" else if ('[' in t) "SQUARE" else if ('(' in t) "ROUND" else "" }
        set(v) {
            fun bare(s: String?) = s?.filter { it !in "[]()" }
            change(Part.TEXT) { n -> if (n.local == "macro" || n.attrs.keys.none { it == "prefix" || it == "suffix" || it == "vertical-align" }) n else n.with(n.attrs.filterKeys { it != "vertical-align" }.mapNotNull { (k, x) -> if (k != "prefix" && k != "suffix") k to x else bare(x)!!.let { b -> if (b.isEmpty()) null else k to b } }.toMap(LinkedHashMap())) }
            top(Part.TEXT) { c -> c.with(children = c.children.map { l -> if (l.local != "layout") l else { val a = LinkedHashMap(l.attrs); val end = a["suffix"].orEmpty()
                when (v) { "SUPERSCRIPT" -> a["vertical-align"] = "sup"; "ROUND" -> { a["prefix"] = "("; a["suffix"] = ")$end" }; else -> { a["prefix"] = "["; a["suffix"] = "]$end" } }
                if (a["delimiter"] == null) a["delimiter"] = ", "; l.with(a) } }) }
        }

    fun xml(): String = XmlTree.write(root)

    companion object {
        /** An address that can lead nowhere: these styles are the person's, not the CSL project's. */
        const val ADDRESS = "http://eureferences.invalid/styles/"
        private val LATE = setOf("rights")
        /** A file name from a title, in plain letters. */
        fun slug(title: String): String = Names.fold(title).map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }.joinToString("").replace(Regex("-+"), "-").trim('-').take(60).ifEmpty { "my-style" }
    }
}
