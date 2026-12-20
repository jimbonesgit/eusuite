package com.fsck.k9.activity.compose

import kotlin.math.max
import kotlin.math.pow

/**
 * eumail (layer file; docs/EUMAIL.md §19): what a search shows, plain Kotlin (tests/people_test.sh). The desktop's rules
 * (EumailSearch.sys.mjs `score`): the person first (from them 60, to them 56, by any name their address goes by), then the
 * words in the subject (25) and the text (8), the exact phrase (12); lately written adds up to 40, halving every 90 days;
 * a conversation stands once, as its best mail.
 */
object EumailSearchCore {
    class Who(val address: String, val name: String?)

    class Mail(
        val account: String, val folder: Long, val uid: String,
        val from: List<Who>, val to: List<Who>,
        val subject: String, val text: String, val at: Long, val read: Boolean,
        /** False: only its headers were read from the server; it is fetched when it is opened. */
        val here: Boolean,
    ) {
        private fun flat(t: String) = " " + EumailPeopleCore.words(t).joinToString(" ") + " "
        private fun flat(w: List<Who>) = w.map { flat(it.name.orEmpty() + " " + it.address) }
        internal val fromWords by lazy { flat(from) }
        internal val toWords by lazy { flat(to) }
        internal val subjectWords by lazy { flat(subject) }
        internal val textWords by lazy { flat(text) }
        /** The same mail in two folders, or here and on the server, stands once. */
        val same: String get() = account + "|" + at / 1000 + "|" + subjectWords + "|" + from.firstOrNull()?.address?.lowercase()
        internal val talk: String get() = account + "|" + subjectWords.trim().replace(AGAIN, "").ifEmpty { same }
    }

    class Hit(val mail: Mail, val score: Double, val mails: Int)

    private val AGAIN = Regex("^((re|aw|wg|fw|fwd|tr|sv|vs) )+")

    /** [people]: the addresses that answer the words under any name they have gone by. */
    fun search(query: String, mails: Collection<Mail>, people: Set<String>, now: Long, most: Int): List<Hit> {
        val asked = EumailPeopleCore.words(query)
        if (asked.isEmpty()) return emptyList()
        fun all(t: String) = asked.all { t.contains(" $it") }
        val phrase = " " + asked.joinToString(" ")
        val hits = LinkedHashMap<String, Pair<Mail, Double>>()
        for (m in mails) {
            val from = m.from.indices.any { m.from[it].address.lowercase() in people || all(m.fromWords[it]) }
            val to = !from && m.to.indices.any { m.to[it].address.lowercase() in people || all(m.toWords[it]) }
            val subject = all(m.subjectWords)
            val text = all(m.textWords)
            if (!from && !to && !subject && !text) {
                // the words spread over the mail ("anna invoice"), or the server found them in a text the phone has not read
                val spread = asked.all { w -> m.fromWords.any { it.contains(" $w") } || m.toWords.any { it.contains(" $w") } || m.subjectWords.contains(" $w") || m.textWords.contains(" $w") }
                if (!spread && m.here) continue
            }
            var score = 5.0
            if (from) score += 60 else if (to) score += 56
            if (subject) score += 25
            if (text) score += if (from || to) 2 else 8
            if (asked.size > 1 && (m.subjectWords.contains(phrase) || m.textWords.contains(phrase))) score += 12
            score += 40 * 0.5.pow(max(0.0, (now - m.at) / 86_400_000.0) / 90)
            val had = hits[m.same]
            // of two copies the one on the phone opens at once
            if (had == null || (m.here && !had.first.here)) hits[m.same] = m to max(score, had?.second ?: 0.0)
        }
        return hits.values.groupBy { it.first.talk }.values
            .map { talk -> talk.maxByOrNull { it.second }!!.let { Hit(it.first, it.second, talk.size) } }
            .sortedWith(compareByDescending<Hit> { it.score }.thenByDescending { it.mail.at }).take(most)
    }

    /** Where [query]'s words start and end in [text], to mark them: a word's beginning only, accents or not. */
    fun marks(text: String, query: String): List<IntRange> {
        val asked = EumailPeopleCore.words(query)
        if (asked.isEmpty()) return emptyList()
        return WORD.findAll(text).mapNotNull { w ->
            val plain = EumailPeopleCore.words(w.value).singleOrNull() ?: return@mapNotNull null
            asked.filter { plain.startsWith(it) }.maxOfOrNull { it.length }?.let { n -> w.range.first until w.range.first + minOf(n, w.value.length) }
        }.toList()
    }

    private val WORD = Regex("[\\p{L}\\p{N}\\p{M}]+")
}
