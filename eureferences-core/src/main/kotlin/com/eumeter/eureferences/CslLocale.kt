package com.eumeter.eureferences

/** A language's words and dates for citations: a CSL locale file, or the part of one a style brings with it. */
class CslLocale(val lang: String, private val terms: Map<String, Term>, val dates: Map<String, XmlTree.Node>, val options: Map<String, String>, /** Who made it and under which licence, as the file says it. */ val rights: String = "") {
    class Term(val one: String, val many: String, val match: String, val gender: String)
    internal fun term(name: String, form: String, genderForm: String): Term? = (if (genderForm.isEmpty()) null else terms["$name|$form|$genderForm"]) ?: terms["$name|$form|"]
    internal val ordinals: Boolean = terms.keys.any { it.startsWith("ordinal") }

    companion object {
        fun parse(xml: String): CslLocale = of(XmlTree.parse(xml))
        fun of(n: XmlTree.Node): CslLocale {
            val terms = HashMap<String, Term>(); val dates = HashMap<String, XmlTree.Node>(); val options = HashMap<String, String>()
            // a word typed with the straight mark is said with the right one, "à l’adresse"
            fun clean(s: String) = Regex("""(?<=\p{L})'(?=\p{L})""").replace(s, "’")
            for (c in n.children) when (c.local) {
                "terms" -> for (t in c.children) if (t.local == "term") {
                    val one = t.children.firstOrNull { it.local == "single" }; val many = t.children.firstOrNull { it.local == "multiple" }
                    val text = if (t.children.isEmpty()) clean(t.text) else clean(one?.text ?: many?.text ?: "")
                    terms["${t["name"]}|${t["form"] ?: "long"}|${t["gender-form"] ?: ""}"] = Term(text, if (many == null) text else clean(many.text), t["match"] ?: "", t["gender"] ?: "")
                }
                "date" -> dates[c["form"] ?: "text"] = c
                "style-options" -> options.putAll(c.attrs)
            }
            return CslLocale((n["xml:lang"] ?: n["lang"] ?: "").replace('_', '-'), terms, dates, options, n.child("info")?.child("rights")?.text?.trim().orEmpty())
        }
    }
}

/** The language a document is written in: what the style brings for it first, then the language's own file, then American English. */
class CslWords(val lang: String, style: List<CslLocale>, file: CslLocale?, last: CslLocale?) {
    private val base = lang.substringBefore('-')
    private val near: List<CslLocale> = (style.filter { it.lang.equals(lang, true) } + style.filter { it.lang.equals(base, true) && !it.lang.equals(lang, true) } + style.filter { it.lang.isEmpty() } + listOfNotNull(file)).distinct()
    private val chain: List<CslLocale> = (near + listOfNotNull(last)).distinct()

    /** A term in [form], or in the form it falls back to; null when no one has it. */
    fun term(name: String, form: String = "long", many: Boolean = false, gender: String = ""): String? {
        val forms = when (form) { "verb-short" -> listOf("verb-short", "verb", "long"); "symbol" -> listOf("symbol", "short", "long"); "verb" -> listOf("verb", "long"); "short" -> listOf("short", "long"); else -> listOf("long") }
        // another form of the word in this language goes before the same form in English
        for (g in listOf(near, chain)) for (f in forms) for (l in g) l.term(name, f, gender)?.let { return if (many) it.many else it.one }
        return null
    }
    /** The sign for a word where any language at hand has one: a language without its own takes the common one. */
    fun symbol(name: String): String? { for (l in chain) l.term(name, "symbol", "")?.let { return it.one }; return null }
    fun gender(name: String): String { for (l in chain) l.term(name, "long", "")?.let { if (it.gender.isNotEmpty()) return it.gender }; return "" }
    fun date(form: String): XmlTree.Node? { for (l in chain) l.dates[form]?.let { return it }; return null }
    fun option(name: String): Boolean { for (l in chain) l.options[name]?.let { return it == "true" }; return false }

    fun ordinal(n: Int, gender: String = ""): String {
        // the endings of one language go together: the first that has any
        val l = chain.firstOrNull { it.ordinals } ?: return "$n"
        val a = kotlin.math.abs(n); val two = a % 100; val one = a % 10
        fun two(x: Int) = x.toString().padStart(2, '0')
        val t = l.term("ordinal-${two(two)}", "long", gender)?.takeIf { x -> when (x.match) { "whole-number" -> a == two; "last-digit" -> false; else -> true } && (two >= 10 || a == two || x.match == "last-two-digits") }
            ?: l.term("ordinal-${two(one)}", "long", gender)?.takeIf { x -> when (x.match) { "whole-number" -> a == one; "last-two-digits" -> two == one; else -> true } }
            ?: l.term("ordinal", "long", gender)
        return "$n" + (t?.one ?: "")
    }
    fun longOrdinal(n: Int, gender: String = ""): String = if (n in 1..10) term("long-ordinal-" + n.toString().padStart(2, '0'), gender = gender) ?: ordinal(n, gender) else ordinal(n, gender)

    internal val marks: CslText.Marks by lazy { CslText.Marks(term("open-quote") ?: "“", term("close-quote") ?: "”", term("open-inner-quote") ?: "‘", term("close-inner-quote") ?: "’", option("punctuation-in-quote")) }
}
