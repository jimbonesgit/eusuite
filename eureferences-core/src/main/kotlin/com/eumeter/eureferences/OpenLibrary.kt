package com.eumeter.eureferences

// The JVM side of asking for a book by its ISBN (docs/EUREFERENCES.md "Check online").

/**
 * AN ISBN, AS PEOPLE WRITE ONE: ten or thirteen digits, with hyphens or spaces or none, with "ISBN" before it or not. It
 * names ONE EDITION of a book. Read only when its check digit is right, and always held as its thirteen digits, so the
 * old ten-digit form and the new one of the same edition are one.
 */
object Isbn {
    private val lead = Regex("""(?i)^\s*isbn(?:-1[03])?\s*:?\s*""")

    /** The thirteen digits, or null when [typed] is no ISBN (a wrong check digit is no ISBN). */
    fun read(typed: String): String? {
        val t = typed.replace(lead, "").trim()
        if (t.isEmpty() || !t.all { it.isDigit() || it == '-' || it == ' ' || it == '\u2010' || it == '\u2011' || it == 'x' || it == 'X' }) return null
        val d = t.filter { it.isLetterOrDigit() }.uppercase()
        return when (d.length) {
            13 -> d.takeIf { x -> x.all { it.isDigit() } && (x.startsWith("978") || x.startsWith("979")) && check13(x.take(12)) == x[12] }
            10 -> if (d.take(9).all { it.isDigit() } && check10(d.take(9)) == d[9]) ("978" + d.take(9)).let { it + check13(it) } else null
            else -> null
        }
    }

    private fun check13(twelve: String): Char = ((10 - twelve.withIndex().sumOf { (i, c) -> (c - '0') * (if (i % 2 == 0) 1 else 3) } % 10) % 10).let { '0' + it }
    private fun check10(nine: String): Char = ((11 - nine.withIndex().sumOf { (i, c) -> (c - '0') * (10 - i) } % 11) % 11).let { if (it == 10) 'X' else '0' + it }

    /** The ten-digit form of the same edition, where there is one (978 only). */
    fun ten(isbn13: String): String? = if (isbn13.length == 13 && isbn13.startsWith("978")) isbn13.substring(3, 12).let { it + check10(it) } else null

    /** Every ISBN a field holds ("978-0-14-032872-1, 0140328726"): each once, as thirteen digits. */
    fun all(field: String): List<String> = field.split(',', ';', '/', '\n').flatMap { p -> read(p)?.let { listOf(it) } ?: p.trim().split(Regex("\\s+")).mapNotNull(::read) }.distinct()

    fun same(a: String, b: String): Boolean = read(a).let { it != null && it == read(b) }

    /**
     * The registration group an ISBN stands in, as "978-2": the language area or country its publisher registered in
     * (978-0 and 978-1 English, 978-2 French, 978-3 German, 978-4 Japan, …). This is the door for a national library's
     * record: one that answers for a group says so by its [RecordSource.idAddress] and stands before the general record
     * in the list. None is built, and no group is preferred: a book of any group goes to the general record.
     */
    fun group(isbn13: String): String {
        if (isbn13.length != 13) return ""
        val r = isbn13.substring(3)
        val n = if (isbn13.startsWith("979")) when { r.startsWith("8") -> 1; else -> 2 } else when {
            r[0] in "01234" || r[0] == '5' || r[0] == '7' -> 1
            r.take(2).toInt() in 80..94 -> 2
            r.take(3).toInt().let { it in 600..649 || it in 950..989 } -> 3
            r.take(4).toInt() in 9900..9989 -> 4
            else -> 5
        }
        return isbn13.take(3) + "-" + r.take(n)
    }
}

/**
 * Open Library (openlibrary.org, kept by the Internet Archive): a catalogue of books from every country that anyone can
 * add to and correct, asked without an account or a key. It is asked BY ISBN ONLY, one address, and answers with that
 * edition: never by a title, which another edition would answer. [base] is another address only in tests.
 */
class OpenLibrarySource(val base: String = BASE) : RecordSource {
    override val name = "Open Library"
    override val host: String = java.net.URI.create(base).let { it.host + if (it.port > 0 && it.port != 443) ":${it.port}" else "" }
    override val about = "A catalogue of books from every country, which anyone can add to and correct, kept by the Internet Archive: a book by the ISBN of one edition."
    override val sends = "The address shown, and that the program asking is called “eureferences”. No name, no account, no cookie, nothing else of your library."
    override val how = "A book is asked for by the ISBN it has here, which names one edition. A work without an ISBN is not asked about: by its title, another edition could answer."
    override val needs = "an ISBN"
    override val idName = "ISBN"
    fun address(isbn13: String): String = "$base/api/books?bibkeys=ISBN:$isbn13&format=json&jscmd=data"
    override fun asks(w: Work): List<String> = emptyList()
    override fun idOf(csl: Map<String, Any?>): String? = Isbn.all(Json.text(csl["ISBN"])).firstOrNull()
    override fun idAddress(typed: String): String? = Isbn.read(typed)?.let(::address)
    override fun lookup(fetch: (String) -> String?): WorkLookup = object : WorkLookup {
        override fun byDoi(doi: String): Work? = null
        override fun search(title: String, author: String, year: Int?): List<Work> = emptyList()
    }
    override fun get(address: String): String? { require(address.startsWith(base)) { "not ${name}'s address: $address" }; return CrossrefLookup.get(address, name) }
    override fun byId(typed: String, fetch: (String) -> String?): RecordSource.Found? {
        val isbn = Isbn.read(typed) ?: return null
        val body = fetch(address(isbn)) ?: return null
        val m = Json.obj(Json.obj(Json.parse(body))?.get("ISBN:$isbn")) ?: return null
        val more = LinkedHashMap<String, String>(); more["ISBN"] = isbn
        Json.text(m["number_of_pages"]).toDoubleOrNull()?.toInt()?.takeIf { it > 0 }?.let { more["number-of-pages"] = it.toString() }
        return RecordSource.Found(work(m), more)
    }

    companion object {
        const val BASE = "https://openlibrary.org"
        private fun names(v: Any?): List<String> = Json.list(v).mapNotNull { Json.text(Json.obj(it)?.get("name")).trim().takeIf { n -> n.isNotEmpty() } }

        /** One edition as Open Library gives it ("jscmd=data") as a [Work]. */
        fun work(m: Map<*, *>): Work {
            fun t(k: String) = Json.text(m[k]).replace(Regex("\\s+"), " ").trim()
            val subtitle = t("subtitle")
            return Work(
                type = "book",
                authors = names(m["authors"]).mapNotNull { Names.parseList(it).first.firstOrNull() ?: Person(it, literal = true) },
                year = Regex("""\b(1[4-9]\d\d|20\d\d)\b""").find(t("publish_date"))?.value?.toInt(),
                title = t("title") + (if (subtitle.isEmpty() || t("title").contains(subtitle)) "" else ": $subtitle"),
                publisher = names(m["publishers"]).firstOrNull().orEmpty(), place = names(m["publish_places"]).firstOrNull().orEmpty(),
            )
        }
    }
}
