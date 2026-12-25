package com.eumeter.eubooks.core

/**
 * ONE STRETCH OF WORDS, ONE HIGHLIGHT. Words chosen over ones already highlighted do not make a second highlight on
 * top of the first: what is chosen and every highlight it runs into become one, from the first word of any of them to
 * the last (as Kindle does). The reader and the PDF's pages ask here which those are.
 */
object Highlights {
    /**
     * For words chosen at [s] until [e] in [chapter]: the whole stretch they make with the placed highlights they run
     * into (and those that stretch then runs into), and those highlights. Highlights that only touch end to start are
     * left as they are: two side by side, in two colours, are two on purpose.
     */
    fun join(notes: List<Annotation>, chapter: Int, s: Int, e: Int): Triple<Int, Int, List<Annotation>> {
        val there = notes.filter { it.kind == Kind.HIGHLIGHT && !it.deleted && it.placement != Placement.UNPLACED && it.anchor?.chapter == chapter }
        var from = s; var to = e
        val taken = LinkedHashMap<String, Annotation>()
        var grew = true
        while (grew) {
            grew = false
            for (a in there) {
                val an = a.anchor ?: continue
                if (a.uid in taken || an.start >= to || an.end <= from) continue
                taken[a.uid] = a; from = minOf(from, an.start); to = maxOf(to, an.end); grew = true
            }
        }
        return Triple(from, to, taken.values.toList())
    }

    /** The other highlights that mark exactly the words [a] marks (made before highlights were joined): they go with it. */
    fun twins(notes: List<Annotation>, a: Annotation): List<Annotation> {
        val an = a.anchor ?: return emptyList()
        return notes.filter { it.uid != a.uid && it.kind == Kind.HIGHLIGHT && !it.deleted && it.placement != Placement.UNPLACED && it.anchor?.let { o -> o.chapter == an.chapter && o.start == an.start && o.end == an.end } == true }
    }
}
