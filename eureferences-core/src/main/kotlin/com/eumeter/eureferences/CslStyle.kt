package com.eumeter.eureferences

/** What a style says of itself. */
class CslInfo(val id: String, val title: String, val short: String, /** author-date, author, numeric, label or note. */ val format: String, val fields: List<String>, val parent: String, val rights: String, val license: String, val updated: String, val summary: String, val authors: List<String>, val lang: String)

/** A citation style, read from its CSL file. Throws [XmlTree.Bad] with the line and plain words when it is not one. */
class CslStyle private constructor(val root: XmlTree.Node, val info: CslInfo) {
    val note: Boolean = root["class"] == "note"
    val numeric: Boolean
    internal val macros: Map<String, XmlTree.Node> = root.all("macro").associateBy { it["name"].orEmpty() }
    internal val citation: XmlTree.Node? = root.child("citation")
    val bibliography: XmlTree.Node? = root.child("bibliography")
    internal val locales: List<CslLocale> = root.all("locale").map { CslLocale.of(it) }
    internal val uses: Set<String>
    /** It stands for another style ([CslInfo.parent]) and has no rules of its own. */
    val dependent: Boolean get() = citation == null && info.parent.isNotEmpty()
    val lang: String get() = root["default-locale"].orEmpty()
    val hanging: Boolean get() = bibliography?.get("hanging-indent") == "true"

    init {
        val seen = HashSet<String>(); val of = HashSet<String>(); val inCitation = HashSet<String>()
        fun walk(n: XmlTree.Node, out: HashSet<String>) { for (c in n.children) { c["variable"]?.split(' ')?.let { if (c.name != "if" && c.name != "else-if") out += it }; c["macro"]?.let { m -> if (c.name == "text" || c.name == "key") { if (seen.add(m + (out === inCitation))) macros[m]?.let { walk(it, out) } } }; walk(c, out) } }
        citation?.child("layout")?.let { walk(it, inCitation) }; seen.clear(); walk(root, of); uses = of
        numeric = info.format == "numeric" || "citation-number" in inCitation
    }

    fun write(): String = XmlTree.write(root)

    companion object {
        private val RENDER = setOf("text", "date", "number", "names", "label", "group", "choose")
        private val TOP = setOf("info", "locale", "macro", "citation", "bibliography")

        fun parse(xml: String): CslStyle = of(XmlTree.parse(xml))
        fun of(root: XmlTree.Node): CslStyle {
            if (root.local != "style") throw XmlTree.Bad(root.line, "this is <${root.name}>, not a citation style")
            val i = root.child("info") ?: throw XmlTree.Bad(root.line, "the style has no <info> with its name")
            fun t(n: String) = i.child(n)?.text?.trim().orEmpty()
            val info = CslInfo(t("id"), t("title").ifEmpty { throw XmlTree.Bad(i.line, "the style has no <title>") }, t("title-short"), i.all("category").firstNotNullOfOrNull { it["citation-format"] }.orEmpty(), i.all("category").mapNotNull { it["field"] },
                i.all("link").firstOrNull { it["rel"] == "independent-parent" }?.get("href").orEmpty(), t("rights"), i.child("rights")?.get("license").orEmpty(), t("updated"), t("summary"), i.all("author").map { it.child("name")?.text?.trim().orEmpty() }.filter { it.isNotEmpty() }, root["default-locale"].orEmpty())
            val s = CslStyle(root, info)
            if (s.citation == null) { if (info.parent.isEmpty()) throw XmlTree.Bad(root.line, "the style has no <citation>, so it cannot write one"); return s }
            check(s); return s
        }

        private fun check(s: CslStyle) {
            for (c in s.root.children) if (c.local !in TOP) throw XmlTree.Bad(c.line, "<${c.name}> does not belong at the top of a style")
            for (part in listOfNotNull(s.citation, s.bibliography)) if (part.child("layout") == null) throw XmlTree.Bad(part.line, "<${part.name}> has no <layout>")
            fun render(n: XmlTree.Node) {
                for (c in n.children) {
                    if (c.local !in RENDER) throw XmlTree.Bad(c.line, "<${c.name}> cannot stand in <${n.name}>")
                    when (c.local) {
                        "text" -> { if (listOf("variable", "macro", "term", "value").none { it in c.attrs }) throw XmlTree.Bad(c.line, "<text> says nothing to write: it needs a variable, a macro, a term or a value")
                            c["macro"]?.let { if (it !in s.macros) throw XmlTree.Bad(c.line, "there is no macro called “$it”") } }
                        "date", "number", "names", "label" -> { if (c["variable"].isNullOrBlank()) throw XmlTree.Bad(c.line, "<${c.name}> does not say which variable")
                            c.child("substitute")?.let { render(it) } }
                        "group" -> render(c)
                        "choose" -> { if (c.children.firstOrNull()?.local != "if") throw XmlTree.Bad(c.line, "<choose> has to begin with <if>")
                            for ((k, b) in c.children.withIndex()) { if (b.local != "if" && b.local != "else-if" && b.local != "else") throw XmlTree.Bad(b.line, "<${b.name}> cannot stand in <choose>"); if (b.local == "else" && k != c.children.lastIndex) throw XmlTree.Bad(b.line, "<else> has to be the last in <choose>"); render(b) } }
                    }
                }
            }
            for (m in s.root.all("macro")) { if (m["name"].isNullOrEmpty()) throw XmlTree.Bad(m.line, "a <macro> without a name"); render(m) }
            for (p in listOfNotNull(s.citation, s.bibliography)) { render(p.child("layout")!!); for (k in p.child("sort")?.children.orEmpty()) { k["macro"]?.let { if (it !in s.macros) throw XmlTree.Bad(k.line, "there is no macro called “$it”") }; if (k["macro"] == null && k["variable"] == null) throw XmlTree.Bad(k.line, "a <key> that names nothing to sort by") } }
            // a macro that ends in itself would never end
            val open = LinkedHashSet<String>(); val done = HashSet<String>()
            fun into(name: String) {
                if (name in done) return
                val m = s.macros[name] ?: return
                if (!open.add(name)) throw XmlTree.Bad(m.line, "the macro “$name” uses itself")
                fun w(n: XmlTree.Node) { for (c in n.children) { if (c.local == "text") c["macro"]?.let { into(it) }; w(c) } }
                w(m); open.remove(name); done += name
            }
            s.macros.keys.forEach { into(it) }
        }
    }
}
