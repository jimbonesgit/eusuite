package com.eumeter.eubooks.core

/**
 * WHICH OF THE PERSON'S BOOKS A KINDLE BOOK IS (docs/EUBOOKS.md, "Matching books").
 * Kindle writes "Pride and Prejudice (Penguin Classics)" by "Austen, Jane"; the
 * EPUB says "Pride & Prejudice" by "Jane Austen". Titles and authors are
 * compared after the noise is taken off; a pair is [Match.sure] only when it
 * clearly beats every other book — otherwise the person confirms it.
 */
object BookMatch {

    data class LibraryBook(val id: String, val title: String, val authors: List<String>)

    data class Match(val book: LibraryBook, val score: Double)

    data class Result(val kindle: KindleBook, val candidates: List<Match>, val sure: Boolean) {
        val best: Match? get() = candidates.firstOrNull()
    }

    const val SURE = 0.85
    const val MARGIN = 0.15
    const val SHOWN = 0.35

    fun match(kindle: KindleBook, library: List<LibraryBook>): Result {
        val scored = library.map { Match(it, score(kindle.title, kindle.author, it)) }
            .filter { it.score >= SHOWN }
            .sortedByDescending { it.score }
            .take(5)
        val best = scored.firstOrNull()?.score ?: 0.0
        val second = scored.getOrNull(1)?.score ?: 0.0
        return Result(kindle, scored, best >= SURE && best - second >= MARGIN)
    }

    /** The titles alone, 0..1 (an author shared by many books is no reason to ask about one of them). */
    fun titleSimilarity(title: String, book: LibraryBook): Double =
        maxOf(titleScore(titleKey(title), titleKey(book.title)), titleScore(mainTitleKey(title), mainTitleKey(book.title)))

    fun score(title: String, author: String, book: LibraryBook): Double {
        val t = titleSimilarity(title, book)
        val ka = authorTokens(author); val kb = book.authors.flatMap { authorTokens(it) }.toSet()
        // an author missing on either side says nothing either way
        val a = if (ka.isEmpty() || kb.isEmpty()) 0.6 else dice(ka, kb)
        return 0.7 * t + 0.3 * a
    }

    private val ARTICLES = setOf("the", "a", "an", "der", "die", "das", "ein", "eine", "le", "la", "les", "l", "un", "une",
        "el", "los", "las", "il", "lo", "gli", "i", "de", "het", "o", "os", "as")
    private val NOISE = setOf("edition", "ed", "kindle", "ebook", "e", "book", "unabridged", "annotated", "illustrated",
        "classics", "classic", "penguin", "vintage", "oxford", "world", "s", "modern", "library", "edn", "ausgabe")

    /** The title's words, without brackets, articles, edition noise or punctuation. */
    fun titleKey(title: String): String = words(stripBrackets(title)).filter { it !in ARTICLES }.joinToString(" ")

    /** Only the part before a subtitle (":" or " - "). */
    fun mainTitleKey(title: String): String = titleKey(stripBrackets(title).split(':', '—', '–').first().split(" - ").first())

    /** Every name part of every author ("Austen, Jane; Smith, J." → austen, jane, smith), initials left out. */
    fun authorTokens(author: String): Set<String> = words(author).filter { it.length > 1 }.toSet()

    private fun stripBrackets(s: String) = s.replace(Regex("""\([^)]*\)|\[[^]]*]"""), " ")

    private fun words(s: String): List<String> =
        Fold.key(s.replace("&", " and ")).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() && it != "and" && it != "und" }

    private fun titleScore(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        val wa = a.split(' ').filter { it !in NOISE }.toSet(); val wb = b.split(' ').filter { it !in NOISE }.toSet()
        // words for meaning, letter pairs for typos and spelling variants
        return maxOf(dice(wa, wb), dice(bigrams(a), bigrams(b)))
    }

    private fun bigrams(s: String): Set<String> = s.replace(" ", "").windowed(2).toSet()

    private fun <T> dice(a: Set<T>, b: Set<T>): Double =
        if (a.isEmpty() || b.isEmpty()) 0.0 else 2.0 * a.intersect(b).size / (a.size + b.size)
}
