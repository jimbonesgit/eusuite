package com.fsck.k9.activity.compose

/**
 * eumail (layer file; docs/EUMAIL.md §20, §27): what a search shows, plain Kotlin (tests/people_test.sh): every mail that
 * answers, newest first, each in a line of its own. (Until 2027-01-01 the best came first and a conversation stood once,
 * as on the computer: a mail newer than the one shown was out of sight behind it, and the figure was not what was listed.)
 */
object EumailSearchCore {
    class Who(val address: String, val name: String?)

    class Mail(
        val account: String, val folder: Long, val uid: String,
        val from: List<Who>, val to: List<Who>,
        val subject: String, val text: String, val at: Long, val read: Boolean,
        /** False: only its headers were read from the server; it is fetched when it is opened. */
        val here: Boolean,
        /** The whole mail in bytes as its server says it, 0 where that is not known. */
        val size: Long = 0L,
    ) {
        private fun flat(t: String) = " " + EumailPeopleCore.words(t).joinToString(" ") + " "
        private fun flat(w: List<Who>) = w.map { flat(it.name.orEmpty() + " " + it.address) }
        private val sameAs by lazy { account + "|" + at / 1000 + "|" + subjectWords + "|" + from.firstOrNull()?.address?.lowercase() }
        internal val fromWords by lazy { flat(from) }
        internal val toWords by lazy { flat(to) }
        internal val subjectWords by lazy { flat(subject) }
        internal val textWords by lazy { flat(text) }
        /** The same mail in two folders, or here and on the server, stands once. */
        val same: String get() = sameAs
        val key: String get() = key(account, folder, uid)
        fun asRead() = Mail(account, folder, uid, from, to, subject, text, at, true, here, size)
        /** Its words made ready before a search asks for them. */
        fun ready() { fromWords; toWords; subjectWords; textWords }
    }

    fun key(account: String, folder: Long, uid: String) = "$account|$folder|$uid"

    /** The mails on the phone that answer [query]. [people]: the addresses that answer the words under any name they have gone by. */
    fun here(query: String, mails: Collection<Mail>, people: Set<String>): List<Mail> {
        val asked = EumailPeopleCore.words(query)
        if (asked.isEmpty()) return emptyList()
        return mails.filter { m ->
            m.from.any { it.address.lowercase() in people } || m.to.any { it.address.lowercase() in people } ||
                // every word somewhere in the mail ("anna invoice")
                asked.all { w -> " $w".let { s -> m.subjectWords.contains(s) || m.textWords.contains(s) || m.fromWords.any { it.contains(s) } || m.toWords.any { it.contains(s) } } }
        }
    }

    /** All of them, newest first. The same mail in two folders stands once: the copy on the phone, which opens at once. */
    fun together(here: Collection<Mail>, found: Collection<Mail>): List<Mail> {
        val all = LinkedHashMap<String, Mail>()
        for (m in here) all.putIfAbsent(m.key, m)
        for (m in found) all.putIfAbsent(m.key, m)
        val out = LinkedHashMap<String, Mail>()
        for (m in all.values) {
            val had = out[m.same]
            when {
                had == null -> out[m.same] = m
                // two mails of one folder are two mails, however alike (a machine that wrote twice in a second)
                had.folder == m.folder -> out[m.same + "|" + m.key] = m
                m.here && !had.here -> out[m.same] = m
            }
        }
        return out.values.sortedByDescending { it.at }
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
