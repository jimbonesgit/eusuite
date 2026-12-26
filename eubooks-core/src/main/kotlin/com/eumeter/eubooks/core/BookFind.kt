package com.eumeter.eubooks.core

/**
 * FINDING WORDS IN A BOOK: the words as typed, folded as the Kindle placer folds them ([Fold]), so
 * "dont", a curly quote, an accent or a capital never hides a place. The folded chapters are kept
 * while the book is open: the first search reads the book once, the next ones are at once.
 */
class BookFind(private val texts: List<() -> String>) {
    /** A place: the range in the chapter's own text, and the line around it ([from], [to] mark the words in [line]). */
    data class Hit(val chapter: Int, val start: Int, val end: Int, val line: String, val from: Int, val to: Int, /** The words stand near each other here, not side by side. */ val apart: Boolean = false)

    private val folded = arrayOfNulls<Folded>(texts.size)

    /** Every place in reading order, at most [limit]. [stop] is asked between chapters. Call off the main thread. */
    fun find(query: String, limit: Int = 500, stop: () -> Boolean = { false }): List<Hit> {
        val q = Fold.key(query)
        if (q.isEmpty()) return emptyList()
        val out = ArrayList<Hit>()
        for (c in texts.indices) {
            if (stop()) return out
            val text = texts[c]()
            val f = folded[c] ?: Fold.fold(text).also { folded[c] = it }
            var i = f.text.indexOf(q)
            while (i >= 0) {
                out += hit(c, text, f.start(i), f.end(i, i + q.length))
                if (out.size >= limit) return out
                i = f.text.indexOf(q, i + q.length)
            }
        }
        return out.ifEmpty { near(q, limit, stop) }
    }

    /**
     * SIDE BY SIDE NOWHERE: the places where all the words stand in one paragraph, within [REACH] letters of each other
     * ("river garden" for "the river ran … in the garden"). From the first of them to the last.
     */
    private fun near(q: String, limit: Int, stop: () -> Boolean): List<Hit> {
        val words = q.split(' ').map { w -> w.trim { !it.isLetterOrDigit() } }.filter { it.isNotEmpty() }.distinct()
        if (words.size < 2) return emptyList()
        // the longest word is the rarest: the others are looked for round it
        val rare = words.maxBy { it.length }; val rest = words - rare
        val out = ArrayList<Hit>()
        for (c in texts.indices) {
            if (stop()) return out
            val text = texts[c](); val f = folded[c] ?: Fold.fold(text).also { folded[c] = it }
            var i = f.text.indexOf(rare); var past = 0
            while (i >= 0) {
                if (i >= past) {
                    val at = f.start(i)
                    val low = f.at(text.lastIndexOf('\n', at.coerceAtMost(text.length - 1)) + 1).coerceAtLeast(i - REACH)
                    val high = f.at(text.indexOf('\n', at).let { if (it < 0) text.length else it }).coerceAtMost(i + rare.length + REACH)
                    var a = i; var b = i + rare.length; var all = true
                    for (w in rest) {
                        val before = f.text.lastIndexOf(w, i).takeIf { it >= low }; val after = f.text.indexOf(w, i).takeIf { it >= 0 && it + w.length <= high }
                        val p = if (before == null) after else if (after == null || i - before <= after - i) before else after
                        if (p == null) { all = false; break }
                        a = minOf(a, p); b = maxOf(b, p + w.length)
                    }
                    if (all && b - a <= REACH) { out += hit(c, text, f.start(a), f.end(a, b)).copy(apart = true); past = b; if (out.size >= limit) return out }
                }
                i = f.text.indexOf(rare, i + rare.length)
            }
        }
        return out
    }

    private fun hit(chapter: Int, text: String, start: Int, rawEnd: Int): Hit {
        var end = rawEnd.coerceIn(start, text.length)
        while (end > start && text[end - 1].isWhitespace()) end--
        // whole words around it, inside its own paragraph
        val low = text.lastIndexOf('\n', (start - 1).coerceAtLeast(0)).let { if (it >= start) -1 else it } + 1
        val high = text.indexOf('\n', end).let { if (it < 0) text.length else it }
        var a = maxOf(low, start - 60)
        if (a > low) { val s = text.indexOf(' ', a); if (s in a until start) a = s + 1 }
        var b = minOf(high, end + 90)
        if (b < high) { val s = text.lastIndexOf(' ', b); if (s > end) b = s }
        val head = if (a > low) "… " else ""
        val line = head + text.substring(a, b) + if (b < high) " …" else ""
        return Hit(chapter, start, end, line, head.length + start - a, head.length + end - a)
    }

    companion object { const val REACH = 400 }
}
