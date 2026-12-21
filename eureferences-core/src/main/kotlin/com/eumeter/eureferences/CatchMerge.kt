package com.eumeter.eureferences

/**
 * SEVERAL SOURCES OF ONE WORK LAID SIDE BY SIDE, BY RULE (docs/EUREFERENCES_CONNECTOR.md §3.3, §3.4). A public record
 * (Crossref, PubMed) and the page itself each say what they know; each field is taken from the source that is trusted
 * most for THAT field, the field remembers where it came from, and where another source says something that matters
 * differently, that is kept beside it for the person to see and take with one press. Nothing is averaged and nothing is
 * guessed: a different count of authors is shown, never mended.
 *
 * Sources are handed in in their order of trust: the registry of the work's identifier first, other records after it,
 * the page last. The few fields with an order of their own are named in [FIRST].
 */
object CatchMerge {
    const val PAGE = "the page"
    const val YOU = "you"

    /** One source: its word for the person ("Crossref", "PubMed", "the page") and the work as it gives it, as a CSL item. */
    class From(val name: String, val item: Map<String, Any?>)
    /** What another source says of a field, as the person reads it. */
    class Other(val text: String, val from: String, val value: Any?)
    class Merged(
        val item: Map<String, Any?>,
        /** Each field's source word. */
        val from: Map<String, String>,
        /** Per field, what other sources say that differs in a way that matters. */
        val others: Map<String, List<Other>>,
        /** Two sources name different DOIs: they are not sure to be the same work. */
        val clash: Boolean,
    )

    /** Fields where another source goes before the registry. */
    private val FIRST = mapOf("abstract" to listOf("PubMed", "Europe PMC"), "container-title-short" to listOf("PubMed"), "language" to listOf("PubMed", PAGE))
    private val ORDER = listOf("type", "title", "author", "editor", "container-title", "container-title-short", "issued", "volume", "issue", "page", "number", "publisher", "publisher-place", "edition",
        "DOI", "PMID", "PMCID", "ISBN", "ISSN", "URL", "accessed", "language", "abstract")
    private val LEFT = setOf("id", "citation-key", "custom", "keyword", "year-suffix")
    private val markup = Regex("<[^>]+>")

    private fun shown(key: String, v: Any?) = Fields.show(key, v)
    private fun dash(s: String) = s.replace(Regex("""\s*[-–—]+\s*"""), "-")
    private fun families(v: Any?) = CslJson.people(v).map { it.family }
    private fun allCaps(s: String) = s.length > 12 && s.any { it.isLetter() } && s.none { it.isLowerCase() }

    /** Whether [a] and [b] say the same of field [key], as far as it matters: capitals, punctuation and a less exact date do not. */
    fun same(key: String, a: Any?, b: Any?): Boolean = when {
        key == "author" || key == "editor" -> { val x = families(a); val y = families(b); x.size == y.size && x.indices.all { Names.sameFamily(x[it], y[it]) || Names.fold(x[it]) == Names.fold(y[it]) } }
        key == "issued" || key == "accessed" -> { val x = CslDate.parts(a).firstOrNull().orEmpty(); val y = CslDate.parts(b).firstOrNull().orEmpty(); val n = minOf(x.size, y.size); n > 0 && x.take(n) == y.take(n) }
        key == "page" -> dash(shown(key, a)) == dash(shown(key, b))
        key == "DOI" -> normalDoi(shown(key, a)) == normalDoi(shown(key, b))
        key == "ISSN" || key == "ISBN" -> { val x = shown(key, a).filter { it.isLetterOrDigit() }; val y = shown(key, b).filter { it.isLetterOrDigit() }; x in y || y in x }
        key == "container-title" -> Names.fold(shown(key, a)) == Names.fold(shown(key, b)) || Names.titleSimilarity(shown(key, a), shown(key, b)) >= 0.8
        key == "abstract" || key == "language" || key == "URL" -> true
        else -> Names.fold(shown(key, a)) == Names.fold(shown(key, b))
    }

    private fun letters(s: String) = s.count { it.isLetter() }
    /** "Maria Elena" for "M. E.": the same person's name written out. */
    private fun fuller(short: Person, long: Person): Boolean =
        letters(long.given) > letters(short.given) && (short.given.isBlank() || short.initialList().let { a -> val b = long.initialList(); a.size <= b.size && a.indices.all { a[it].equals(b[it], ignoreCase = true) } })

    private fun tidy(key: String, v: Any?, from: String): Any? = when {
        v is String && key == "title" -> markup.replace(v, "").replace(Regex("\\s+"), " ").trim().let { if (from == "PubMed") it.removeSuffix(".") else it }
        v is String && key != "abstract" -> markup.replace(v, "").replace(Regex("\\s+"), " ").trim()
        else -> v
    }
    private fun has(v: Any?) = v != null && v != "" && !(v is List<*> && v.isEmpty())

    fun merge(sources: List<From>): Merged {
        val keys = (ORDER.filter { k -> sources.any { has(it.item[k]) } } + sources.flatMap { it.item.keys }.filter { it !in ORDER && it !in LEFT }).distinct()
        val item = LinkedHashMap<String, Any?>(); val from = LinkedHashMap<String, String>(); val others = LinkedHashMap<String, List<Other>>(); var clash = false
        for (k in keys) {
            val order = FIRST[k]?.let { first -> sources.sortedBy { s -> first.indexOf(s.name).let { if (it < 0) first.size else it } } } ?: sources
            // a record that does not know the kind ("document") says nothing about it, and the page never overrides one that does
            var said = order.map { it to tidy(k, it.item[k], it.name) }.filter { (_, v) -> has(v) && !(k == "type" && (v == "document" || !Fields.known(Json.text(v)))) }
            if (k == "type" && said.isEmpty()) said = order.map { it to it.item[k] }.filter { has(it.second) }
            if (said.isEmpty()) continue
            var (best, value) = said.first()
            // a title shouted in capitals loses to one written in mixed case
            if ((k == "title" || k == "container-title") && allCaps(Json.text(value))) said.firstOrNull { (_, v) -> !allCaps(Json.text(v)) && same(k, v, value) }?.let { best = it.first; value = it.second }
            var word = best.name
            if (k == "author" || k == "editor") {
                // the same people in the same order: each name as the source that writes it out most fully
                val base = Json.list(value).mapNotNull { Json.obj(it) }; val mine = CslJson.people(value)
                val out = ArrayList<Any?>(base); val lent = LinkedHashSet<String>()
                for ((s, v) in said) if (s !== best && same(k, value, v)) {
                    val theirs = CslJson.people(v); val raw = Json.list(v).mapNotNull { Json.obj(it) }
                    if (theirs.size != mine.size || raw.size != base.size) continue
                    for (i in mine.indices) { val now = CslJson.people(listOf(out[i])).firstOrNull() ?: continue; if (!now.literal && !theirs[i].literal && fuller(now, theirs[i])) { out[i] = LiveField.strings(base[i]) + ("given" to theirs[i].given); lent += s.name } }
                }
                if (lent.isNotEmpty()) { value = out; word = (listOf(best.name) + lent).joinToString(", ") }
            }
            item[k] = value; from[k] = word
            val differ = said.filter { (s, v) -> s !== best && !same(k, value, v) }.map { (s, v) -> Other(shown(k, v), s.name, v) }.distinctBy { Names.fold(it.text) }
            if (differ.isNotEmpty()) { others[k] = differ; if (k == "DOI") clash = true }
        }
        // the resolver's address says nothing the DOI does not
        if (has(item["DOI"]) && Regex("""^https?://(?:dx\.)?doi\.org/""").containsMatchIn(Json.text(item["URL"]))) { item.remove("URL"); from.remove("URL"); others.remove("URL") }
        return Merged(item, from, others, clash)
    }
}
