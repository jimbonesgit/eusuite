// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.emoji

/** The emoji page's one setting of ours, and the figures the page is laid by. */
object EuEmoji {
    /** On (as it starts): every category in one list to scroll. Off: HeliBoard's page per category. */
    const val PREF_ONE_LIST = "eu_emoji_one_list"
    const val DEFAULT_ONE_LIST = true

    /** The height of the emoji page's bottom row, beside that of a row of letters. */
    const val BOTTOM = 0.72f

    /**
     * The order the one list runs in: what was used lately first, when there is any, then HeliBoard's own order
     * of categories untouched (never by name). With nothing used yet the list begins at the first real category,
     * so the page never opens on an empty row.
     */
    fun <C> order(shown: List<C>, recents: C, recentsEmpty: Boolean): List<C> {
        val rest = shown.filter { it != recents }
        return if (recentsEmpty || recents !in shown) rest else listOf(recents) + rest
    }

    /**
     * How wide the search field is beside the category icons, as a weight where each icon weighs 1: about a
     * fifth of the row, and never narrower than two icons, so that its word can be read.
     */
    fun searchWeight(tabs: Int): Float = maxOf(2f, tabs / 4f)
}

/**
 * THE ONE LIST'S ARITHMETIC, without Android: the categories in order, each a heading followed by its pages
 * (a page is HeliBoard's own unit, a few rows of emoji), and which row of the list is what.
 *
 * Categories are added at the end as their size becomes known (the keyboard reads a category's file the first
 * time it is needed, and reading all of them at once would stall the opening).
 */
class EmojiSections<C> {
    private val categories = ArrayList<C>()
    private val pages = ArrayList<Int>()
    /** Where each category's heading is in the list. */
    private val starts = ArrayList<Int>()

    /** Rows in the list: every heading and every page. */
    var count = 0
        private set

    val size get() = categories.size

    fun clear() {
        categories.clear(); pages.clear(); starts.clear(); count = 0
    }

    /** Adds a category at the end and answers where its heading is. A category is never added twice. */
    fun add(category: C, pageCount: Int): Int {
        val at = headingOf(category)
        if (at >= 0) return at
        val start = count
        categories.add(category); pages.add(maxOf(0, pageCount)); starts.add(start)
        count += 1 + maxOf(0, pageCount)
        return start
    }

    fun categories(): List<C> = categories.toList()

    operator fun contains(category: C) = category in categories

    /** The row of this category's heading, or -1 when the list does not hold it. */
    fun headingOf(category: C): Int {
        val i = categories.indexOf(category)
        return if (i < 0) -1 else starts[i]
    }

    /** How many pages this category has in the list, or -1 when the list does not hold it. */
    fun pagesOf(category: C): Int {
        val i = categories.indexOf(category)
        return if (i < 0) -1 else pages[i]
    }

    private fun sectionAt(position: Int): Int {
        if (position < 0 || position >= count) return -1
        var low = 0
        var high = starts.size - 1
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (starts[mid] <= position) low = mid else high = mid - 1
        }
        return low
    }

    fun categoryAt(position: Int): C? = sectionAt(position).let { if (it < 0) null else categories[it] }

    fun isHeading(position: Int): Boolean = sectionAt(position).let { it >= 0 && starts[it] == position }

    /** Which of its category's pages this row is, from 0; -1 for a heading or a row outside the list. */
    fun pageAt(position: Int): Int = sectionAt(position).let { if (it < 0) -1 else position - starts[it] - 1 }

    /** The row of a page of a category, kept inside that category; -1 when the list does not hold it. */
    fun rowOf(category: C, page: Int): Int {
        val i = categories.indexOf(category)
        if (i < 0) return -1
        return starts[i] + 1 + page.coerceIn(-1, pages[i] - 1)
    }

    /**
     * The category whose icon is marked: the one the top row of what is seen belongs to. At the very end of
     * the whole list the last category is marked instead, because its heading can never reach the top when it
     * is shorter than the page.
     */
    fun marked(firstVisible: Int, atEnd: Boolean): C? =
        if (atEnd && categories.isNotEmpty()) categories.last() else categoryAt(firstVisible)
}
