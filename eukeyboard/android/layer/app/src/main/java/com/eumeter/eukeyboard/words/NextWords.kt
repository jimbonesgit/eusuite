// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

/**
 * WHAT A PERSON TYPES OFTEN, COUNTED IN PLAIN LINES (Jim, 2027-01-01, T73 and T67): which word follows which two, and
 * the addresses typed. Pure Kotlin, tested on the JVM; the keyboard's side is [EuNext]. A line of the file is
 *
 *     see,you,tomorrow,4,2027/01/01        the two words before, the word that followed, how often, when last
 *     ann@example.com,2,2027/01/01         an address, how often, when last
 *
 * The two words before are in small letters; an empty one is the start of a sentence.
 */
class Counted(private val width: Int, private val most: Int) {
    data class Line(val words: List<String>, val times: Int, val day: String)
    private val lines = HashMap<List<String>, Line>()
    private val after = HashMap<String, MutableSet<List<String>>>()          // the word before → the lines about it

    private fun key(words: List<String>) = if (width > 1) words[width - 2] else ""
    private fun put(l: Line) { lines[l.words] = l; after.getOrPut(key(l.words)) { LinkedHashSet() } += l.words }
    private fun drop(words: List<String>): Line? = lines.remove(words)?.also { after[key(words)]?.let { s -> s -= words; if (s.isEmpty()) after -= key(words) } }

    @Synchronized fun add(words: List<String>, day: String) {
        require(words.size == width)
        put(Line(words, (lines[words]?.times ?: 0) + 1, day))
        // full: what was seen least and longest ago makes room, a tenth at a time
        if (lines.size > most) lines.values.sortedWith(compareBy<Line> { it.times.coerceAtMost(2) }.thenBy { it.day }.thenBy { it.times }).take(most / 10 + 1).forEach { drop(it.words) }
    }
    /** One typing of it was taken back. */
    @Synchronized fun less(words: List<String>) { val l = lines[words] ?: return; if (l.times <= 1) drop(words) else put(l.copy(times = l.times - 1)) }
    /** Forgotten; what is returned can be put [back]. */
    @Synchronized fun forget(which: (Line) -> Boolean): List<Line> = lines.values.filter(which).onEach { drop(it.words) }
    @Synchronized fun back(were: List<Line>) { for (l in were) put(l.copy(times = l.times + (lines[l.words]?.times ?: 0))) }

    /** Every line, the most often typed first. */
    @Synchronized fun all(): List<Line> = lines.values.sortedWith(compareByDescending<Line> { it.times }.thenByDescending { it.day })
    fun text(): String = all().joinToString("") { l -> l.words.joinToString(",") + "," + l.times + "," + l.day + "\n" }

    /**
     * The words that followed [before] (and, before it, [earlier]) at least twice, the likeliest first: having followed
     * both words says three times as much as having followed the last one alone.
     */
    @Synchronized fun next(earlier: String, before: String, max: Int): List<String> {
        val about = after[before]?.mapNotNull { lines[it] } ?: return emptyList()
        return about.groupBy { it.words.last() }.filterValues { l -> l.sumOf { it.times } >= TWICE }.entries
            .sortedWith(compareByDescending<Map.Entry<String, List<Line>>> { e -> e.value.sumOf { it.times * if (it.words[0] == earlier) 3 else 1 } }.thenByDescending { e -> e.value.maxOf { it.day } })
            .take(max).map { it.key }
    }

    /** What [next] offers, for the page: one word after another, whatever stood before them, and the lines it is made of. */
    class After(val before: String, val word: String, val lines: List<Line>) { val times = lines.sumOf { it.times } }
    @Synchronized fun pairs(): List<After> = lines.values.groupBy { key(it.words) to it.words.last() }.map { (k, l) -> After(k.first, k.second, l) }
        .filter { it.times >= TWICE }.sortedWith(compareByDescending<After> { it.times }.thenByDescending { p -> p.lines.maxOf { it.day } })

    companion object {
        const val TWICE = 2
        private val DAY = Regex("\\d{4}/\\d{2}/\\d{2}")
        /** [text] as it was written by [Counted.text], or by hand: a line that is none is skipped. */
        fun read(text: String, width: Int, most: Int): Counted = Counted(width, most).also { c ->
            for (l in text.lineSequence()) { val f = l.split(','); if (f.size != width + 2 || f[width - 1].isEmpty() || !DAY.matches(f[width + 1])) continue
                if (c.lines.size >= most) break
                c.put(Line(f.take(width), f[width].toIntOrNull()?.coerceIn(1, 1_000_000) ?: continue, f[width + 1])) } }
    }
}
