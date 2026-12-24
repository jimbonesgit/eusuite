package com.eumeter.eubooks.core

import java.util.Locale

/**
 * WHAT A BOOK IS CALLED AND WHO WROTE IT, as the shelf shows it (Jim, 2026-12-23: a book stood on the shelf as
 * "test" by "test" and opened as a proper book; authors stood as "Last, First" beside "First Last"; some titles
 * came ALL IN CAPITALS). A file's own details are a converter's or a publisher's, and some are leftovers. The
 * rules, each careful and none a guess:
 *
 * THE TITLE. The file's own title (`dc:title`, the main one of several) is taken unless it is a PLACEHOLDER:
 * empty; one of a short list of leftover words ("test", "untitled", "unknown", "document"…); a file's name with
 * its kind ("book.indd", "final.docx"); only digits or a hash; the same words as its author; or the same as the
 * file's own name where that name is no title (underscores, long numbers). Then, in this order, the first that
 * is not itself a placeholder: the title the book's contents file gives (the NCX `docTitle`), the heading of the
 * book's title page (a first page that is nearly only a heading, and not "Contents", "Chapter 1"…), the file's
 * name. Where each came from is kept ([From]) and shown on the book's page. What the person types there wins
 * over all of it, for good.
 *
 * ALL CAPITALS. A title with no small letter at all, longer than an acronym (two words, or one of six letters
 * or more), is shown in title case: every word capital-first; the small words of English, French, German,
 * Spanish and Italian (of, the, de, la, und, von…) small unless first or after a colon; Roman numerals of I, V
 * and X and a short list of known acronyms (USA, NASA, DNA…) left as they are; a word with a digit or a full
 * stop inside left as it is; O'BRIEN → O'Brien, L'ÉTRANGER → L'Étranger. A script without capitals (Japanese,
 * Chinese, Arabic…) is never touched. The file's own spelling stays in the data ([Named.said]).
 *
 * AUTHORS ([author]). One form on the shelf: "First Last". "Last, First" (one comma) is turned round, with a
 * suffix kept at the end ("King, Martin Luther, Jr." → "Martin Luther King Jr.") and particles where they were
 * ("Beethoven, Ludwig van" → "Ludwig van Beethoven"; "van Gogh, Vincent" → "Vincent van Gogh"). NOT turned
 * round: a name of an institution (Press, University, Inc…); a name written in Chinese, Japanese or Korean
 * script, and any name in a book whose language is Japanese, Chinese, Korean, Hungarian or Vietnamese, where
 * the family name rightly comes first (the comma goes, the order stays). A name with no comma is never
 * reordered: nothing tells which word is the family name. Several authors in one field are parted at ";", "&"
 * and " and " (not inside a firm's name). Only authors are shown: translators, editors and illustrators are
 * left out unless the book names no author at all. The same person written two ways is one ([authorKey]).
 */
object BookNames {

    /** Where the title on the shelf came from, in words for the book's page. */
    enum class From(val words: String) {
        BOOK("from the book's own details"),
        CONTENTS("from the book's table of contents, because its own details say a placeholder"),
        TITLE_PAGE("from the book's title page, because its own details say a placeholder"),
        FILE("from the file's name, because the book's own details give no real title"),
        PERSON("as you wrote it"),
    }

    /** A series the book says it belongs to, and its place in it ("2", "2.5"; empty when not said). */
    data class Series(val name: String, val index: String = "")

    /** [title]: as shown. [said]: the file's own title, as it stands there. [sort]: each author's sort form ("Austen, Jane"). */
    data class Named(val title: String, val authors: List<String>, val sort: List<String>, val from: From, val said: String)

    /** One `dc:creator` (or contributor) as the file has it. */
    data class Creator(val name: String, val fileAs: String = "", val role: String = "")

    private val PLACEHOLDERS = setOf("test", "testing", "test book", "test title", "untitled", "untitled document", "untitled book",
        "unknown", "unknown title", "no title", "notitle", "title", "book title", "book", "ebook", "e book", "document", "new document",
        "new book", "sample", "unnamed", "none", "null", "n a", "na", "tbd", "temp", "tmp", "default", "placeholder", "converted ebook",
        "word document", "x", "xx", "xxx", "asdf", "foo", "bar", "lorem ipsum", "your title", "your book title", "title here",
        "enter title", "insert title", "calibre", "cover")
    private val PLACEHOLDER_AUTHORS = setOf("test", "testing", "unknown", "unknown author", "author", "authors", "admin", "administrator",
        "user", "owner", "none", "null", "n a", "na", "calibre", "your name", "author name", "name", "x", "xx", "xxx", "asdf",
        "various", "anon")
    private val FILE_KIND = Regex("""(?i).+\.(indd|docx?|pdf|epub|rtf|txt|html?|xhtml|qxd|qxp|pages|odt|mobi|azw3?|kfx|tex|opf)$""")
    private val NOT_A_TITLE = Regex("""(?i)^(table of contents|contents|cover|title page|titlepage|copyright.*|dedication|epigraph|foreword|preface|prologue|introduction|acknowledge?ments|about the author|also by.*|praise for.*|(chapter|part|book|volume|section|kapitel|chapitre|capitulo|capítulo)\s+([0-9]+|[ivxlc]+|one|two|three|first)\b.*|[0-9]+|[ivxlc]+)$""")

    private fun key(s: String): String = Fold.key(s).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    /** A title that says nothing of the book: a converter's or a publisher's leftover. */
    fun placeholder(title: String): Boolean {
        val t = title.trim()
        val k = key(t)
        return k.isEmpty() || k in PLACEHOLDERS || FILE_KIND.matches(t) ||
            (k.length >= 8 && k.all { it.isDigit() || it == ' ' }) || Regex("[0-9a-f]{16,}").matches(k.replace(" ", ""))
    }

    fun placeholderAuthor(name: String): Boolean = key(name).let { it.isEmpty() || it in PLACEHOLDER_AUTHORS }

    /** A file's name as a title would stand: its kind and underscores off. */
    fun fromFile(fileName: String): String = BookFiles.plainName(fileName.substringAfterLast('/')).replace('_', ' ').replace(Regex("\\s+"), " ").trim()

    /**
     * A title that reads like a file's name, though the book gives it as its title ("book_final_v2 (1)", "Draft3.docx"):
     * underscores, a copy's number in brackets at the end, a version's or a draft's mark. Shown as it is, and offered
     * under "Check details".
     */
    fun fileLike(title: String): Boolean {
        val t = title.trim()
        return '_' in t || FILE_KIND.matches(t) || Regex("""\(\d{1,3}\)$""").containsMatchIn(t) ||
            Regex("""(?i)[-. ]v\d{1,3}$""").containsMatchIn(t) || Regex("""(?i)[-](final|draft|copy)\d*$""").containsMatchIn(t)
    }

    /** A file's name that is only a code ("b003", "book-07", "0012"): no better a title than a leftover word. */
    private fun codeName(stem: String) = stem.trim().let { t -> t.length < 4 || Regex("""^\p{L}{0,6}[-_ .]?\d+$""").matches(t) || (t.none { it == ' ' || it == '_' || it == '-' } && t.length > 24) }

    /** A file's name that is no title: numbers, underscores, one long run. */
    private fun junkName(stem: String) = '_' in stem || Regex("\\d{4,}").containsMatchIn(stem) || (' ' !in stem.trim() && stem.length > 24)

    /**
     * The title to show. [said]: the file's own (`dc:title`); [contents]: the NCX's docTitle; [heading]: the title
     * page's heading, when the book has such a page; [fileName]: the person's file.
     */
    fun title(said: String, authors: List<String>, contents: String?, heading: () -> String?, fileName: String): Pair<String, From> {
        val own = said.replace(Regex("\\s+"), " ").trim()
        val stem = BookFiles.plainName(fileName.substringAfterLast('/'))
        val k = key(own)
        val weak = placeholder(own) || (authors.isNotEmpty() && authors.any { key(it) == k }) ||
            (k == key(stem) && junkName(stem))
        if (!weak) return shown(own) to From.BOOK
        fun good(s: String?) = s?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { !placeholder(it) && key(it) != k && it.length <= 300 }
        good(contents)?.let { return shown(it) to From.CONTENTS }
        good(heading())?.takeIf { !NOT_A_TITLE.matches(it.trim()) }?.let { return shown(it) to From.TITLE_PAGE }
        val file = fromFile(fileName)
        // a title that is only its author's name, or its file's odd name, is still what the book says: kept when nothing better is found
        if (own.isNotEmpty() && !placeholder(own)) return shown(own) to From.BOOK
        // the file's name stands in only when it says more than the book did: "b003" for a book titled "test" does not
        if (!placeholder(file) && (own.isEmpty() || !codeName(BookFiles.plainName(fileName.substringAfterLast('/'))))) return file to From.FILE
        return (own.ifEmpty { file }.ifEmpty { "Untitled" }) to if (own.isEmpty()) From.FILE else From.BOOK
    }

    // ── ALL CAPITALS ────────────────────────────────────────────────────────

    private val SMALL = setOf("a", "an", "the", "and", "but", "or", "nor", "for", "of", "in", "on", "at", "to", "by", "with", "from", "as", "vs",
        "de", "du", "des", "la", "le", "les", "et", "au", "aux", "un", "une", "en",
        "der", "die", "das", "und", "von", "vom", "zu", "zur", "zum", "im", "dem", "den", "ein", "eine", "für", "mit",
        "el", "los", "las", "y", "del", "al", "di", "da", "il", "lo", "gli", "e", "ed", "van", "het", "een")
    private val ACRONYMS = setOf("USA", "UK", "US", "EU", "UN", "USSR", "GDR", "DDR", "NASA", "FBI", "CIA", "KGB", "NSA", "BBC", "NATO", "UNESCO",
        "DNA", "RNA", "AI", "TV", "PC", "CPU", "GPU", "HTML", "CSS", "SQL", "PHP", "API", "CEO", "MBA", "NYC", "UFO", "HIV", "AIDS",
        "GPS", "ISBN", "JFK", "FDR", "MIT", "IBM", "DIY", "FAQ", "OK", "WWI", "WWII", "UX", "UI", "BC", "AD", "LSD", "SOS", "RAF", "IRA", "PLO", "GDP")
    private val ROMAN = Regex("[IVX]{2,}")

    /** A title as shown: one written ALL IN CAPITALS in title case (the rule at the top); any other as it is. */
    fun shown(title: String, language: String = ""): String {
        val letters = title.filter { it.isLetter() }
        val cased = letters.filter { it.isUpperCase() || it.isLowerCase() }
        if (cased.isEmpty() || cased.any { it.isLowerCase() }) return title
        val words = title.trim().split(Regex("\\s+"))
        if (words.size < 2 && cased.length < 6) return title
        val locale = when (language.take(2).lowercase()) { "tr" -> Locale("tr"); "az" -> Locale("az"); else -> Locale.ROOT }
        var first = true
        return words.joinToString(" ") { w ->
            val out = word(w, first, locale)
            first = w.endsWith(":") || w.endsWith("—") || w.endsWith("–") || (w.endsWith(".") && w.length > 2) || w.endsWith("?") || w.endsWith("!")
            out
        }
    }

    private fun word(w: String, first: Boolean, locale: Locale): String {
        val core = w.trim { !it.isLetterOrDigit() }
        if (core.isEmpty()) return w
        // a word with a digit or a full stop inside ("3D", "U.S.A."), a Roman numeral, a known acronym: as it is
        if (core.any { it.isDigit() } || '.' in core || ROMAN.matches(core) || core in ACRONYMS) return w
        val low = core.lowercase(locale)
        val shaped = if (!first && low in SMALL) low else low.split('-').joinToString("-") { part ->
            val ap = part.indexOfFirst { it == '\'' || it == '’' }
            // O'BRIEN, L'ÉTRANGER, D'ARTAGNAN: the letter after a one-letter start is a capital too
            if (ap == 1 && part.length > 2) cap(part.substring(0, 2), locale) + cap(part.substring(2), locale)
            else cap(part, locale)
        }
        return w.replace(core, shaped)
    }

    private fun cap(s: String, locale: Locale) = s.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }

    // ── AUTHORS ─────────────────────────────────────────────────────────────

    private val SUFFIX = Regex("""(?i)^(jr|sr|ii|iii|iv|v|ph\.?d|m\.?d|esq|d\.?phil|obe|cbe|s\.?j)\.?$""")
    private val FIRM = Regex("""(?i)\b(inc|ltd|llc|gmbh|press|university|universität|université|institute|institut|society|association|company|co|group|foundation|committee|department|ministry|museum|editors|staff|team|library|council|agency|corporation|corp|publishing|publishers|verlag|éditions|editions|collective|project|magazine|review|times|school|college|academy|church|organization|organisation)\b""")
    private val FAMILY_FIRST = setOf("ja", "zh", "ko", "hu", "vi")

    private fun eastern(s: String) = s.any { c ->
        val b = Character.UnicodeScript.of(c.code)
        b == Character.UnicodeScript.HAN || b == Character.UnicodeScript.HIRAGANA || b == Character.UnicodeScript.KATAKANA || b == Character.UnicodeScript.HANGUL
    }

    /** What a name says of the person in brackets after it ("(Translator)", "(ed.)"), as a role's code; null when it says nothing known. */
    private val ROLE_WORDS = Regex("""(?i)\s*[(\[]\s*(author|aut|translator|translated by|trans|tr|trl|editor|edited by|ed|eds|edt|illustrator|illustrated by|illus|ill|foreword|introduction|intro|afterword|narrator|compiler|contributor|adapter|photographer)\.?\s*[)\]]\s*$""")
    private fun roleOf(word: String) = when (word.lowercase().trimEnd('.')) { "author", "aut" -> "aut"; else -> "other" }

    /** A name with what stands in brackets after it taken off, and what that said: "aut", "other", or "" when there was nothing. */
    fun bare(name: String): Pair<String, String> {
        val m = ROLE_WORDS.find(name) ?: return name to ""
        return name.substring(0, m.range.first).trim() to roleOf(m.groupValues[1])
    }

    /** A person's name written ALL IN CAPITALS ("OMAR CASTELLAN") in its usual form; initials, particles and a firm's name as the title rule has them. */
    private fun nameCase(name: String, language: String): String {
        val cased = name.filter { it.isUpperCase() || it.isLowerCase() }
        if (cased.length < 4 || cased.any { it.isLowerCase() } || name.trim().split(Regex("\\s+")).size < 2 || FIRM.containsMatchIn(name)) return name
        val locale = when (language.take(2).lowercase()) { "tr" -> Locale("tr"); "az" -> Locale("az"); else -> Locale.ROOT }
        // a single letter is an initial and stays a capital; "VAN", "DE" between names go small as in a title
        return name.trim().split(Regex("\\s+")).mapIndexed { i, w -> if (w.trim { !it.isLetter() }.length == 1) w else word(w, i == 0, locale) }.joinToString(" ")
    }

    /** One person's name as shown, and its sort form. [language]: the book's (`dc:language`). */
    fun author(name: String, fileAs: String = "", language: String = ""): Pair<String, String> {
        val n = nameCase(bare(name.replace(Regex("\\s+"), " ").trim()).first, language).trim(';', ',').trim()
        val f = nameCase(bare(fileAs.replace(Regex("\\s+"), " ").trim()).first, language).trim(';', ',').trim()
        // an element with nothing in it but a file-as; a name that is the sort form while file-as is the plain one
        val given = when { n.isEmpty() -> f; ',' in n && f.isNotEmpty() && ',' !in f -> f; else -> n }
        val sortGiven = when { ',' in f -> f; ',' in n -> n; else -> "" }
        if (',' !in given) return given to sortGiven.ifEmpty { sortOf(given, language) }
        if (FIRM.containsMatchIn(given)) return given to given
        val parts = given.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) return parts.firstOrNull().orEmpty().let { it to it }
        val suffix = parts.drop(1).filter { SUFFIX.matches(it) }
        val rest = parts.drop(1).filter { !SUFFIX.matches(it) }
        val family = parts[0]
        if (rest.isEmpty()) return (listOf(family) + suffix).joinToString(" ") to given
        if (rest.size > 1) return given to given          // more commas than a name has: left as written
        val keepOrder = eastern(given) || language.take(2).lowercase() in FAMILY_FIRST
        val shown = if (keepOrder) "$family ${rest[0]}" else "${rest[0]} $family"
        return (listOf(shown) + suffix).joinToString(" ") to given
    }

    private fun sortOf(shown: String, language: String): String {
        val w = shown.split(' ').filter { it.isNotEmpty() }
        if (w.size < 2 || eastern(shown) || language.take(2).lowercase() in FAMILY_FIRST || FIRM.containsMatchIn(shown)) return shown
        var n = w.size - 1
        val tail = if (SUFFIX.matches(w[n]) && n >= 2) { n--; ", " + w.last() } else ""
        return w[n] + ", " + w.take(n).joinToString(" ") + tail
    }

    /** A field that may hold several people ("A; B", "A & B", "A and B") in its parts. */
    fun people(field: String): List<String> {
        val byList = field.split(';', '|', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        return byList.flatMap { one ->
            if (FIRM.containsMatchIn(one)) return@flatMap listOf(one)
            val cut = one.split(Regex("""\s+&\s+|\s+(?i:and|und|et)\s+"""))
            // "Simon and Schuster", "Marks & Spencer": a single word on a side is no person's name
            if (cut.size > 1 && cut.all { it.trim().contains(' ') || ',' in it }) cut.map { it.trim() } else listOf(one)
        }
    }

    /** The authors to show, and their sort forms: only authors where the book names roles; placeholders out; one person once. */
    fun authors(creators: List<Creator>, fallback: List<String> = emptyList(), language: String = ""): Pair<List<String>, List<String>> {
        // "Jane Doe (Translator)": what the brackets say is the person's part where the book names none
        val real = creators.filter { it.name.isNotBlank() || it.fileAs.isNotBlank() }.map { c -> if (c.role.isBlank()) c.copy(role = bare(c.name.ifBlank { c.fileAs }).second) else c }
        val writers = real.filter { it.role.isBlank() || it.role.lowercase() in setOf("aut", "author") }.ifEmpty { real }
        val seen = HashSet<String>()
        val out = ArrayList<Pair<String, String>>()
        fun take(name: String, fileAs: String) {
            val fields = people(name.ifBlank { fileAs })
            for ((i, p) in fields.withIndex()) {
                val (shown, sort) = author(p, if (fields.size == 1) fileAs else "", language)
                if (shown.isEmpty() || placeholderAuthor(shown) || !seen.add(authorKey(shown))) continue
                out += shown to sort
                if (i > 50) break
            }
        }
        for (c in writers) take(c.name, c.fileAs)
        if (out.isEmpty()) for (f in fallback) take(f, "")
        return out.map { it.first } to out.map { it.second }
    }

    /** The same person however written: "Tolkien, J.R.R." and "J. R. R. Tolkien" are one. */
    fun authorKey(name: String): String =
        Fold.key(name.replace('.', ' ')).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.sorted().joinToString(" ")
}
