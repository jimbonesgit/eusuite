package com.fsck.k9.activity.compose

import java.text.Normalizer
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

/**
 * eumail (layer file; docs/EUMAIL.md §13): who To, Cc and Bcc suggest, plain Kotlin (tests/people_test.sh). The rules are
 * the desktop's (EumailSearch.sys.mjs): every name an address has gone by in the mail finds it, "Doe, Jane" as "Jane Doe",
 * with or without accents; what is written to much and lately leads; of one person's addresses the one last used comes first.
 */
object EumailPeopleCore {
    class Person(val address: String) {
        /** Every name seen -> its newest mail's time (ms). */
        val names = HashMap<String, Long>()
        var mails = 0
        var last = 0L
        internal var words: Set<String> = emptySet()
    }

    /** The people met so far, an address each. Filled from the mails once, then asked per letter. */
    class Directory(private val mine: Set<String>) {
        private val people = HashMap<String, Person>()
        val size get() = people.size

        fun met(address: String?, name: String?, at: Long) {
            val a = address?.trim()?.lowercase().orEmpty()
            if ('@' !in a || a in mine) return
            val p = people.getOrPut(a) { Person(a) }
            p.mails++
            p.last = max(p.last, at)
            named(p, name, at)
        }

        /** What was learnt of an address earlier (from the server's headers): the same mails are partly met here too, so the larger count stands. */
        fun known(address: String, names: Map<String, Long>, mails: Int, last: Long) {
            val a = address.trim().lowercase()
            if ('@' !in a || a in mine) return
            val p = people.getOrPut(a) { Person(a) }
            p.mails = max(p.mails, mails)
            p.last = max(p.last, last)
            for ((n, at) in names) named(p, n, at)
        }

        fun all(): Collection<Person> = people.values
        fun mailsWith(address: String): Int = people[address.lowercase()]?.mails ?: 0

        private fun named(p: Person, name: String?, at: Long) {
            val n = name?.trim()?.trim('"', '\'')?.trim().orEmpty()
            if (n.isEmpty() || n.lowercase() == p.address) return
            p.names[n] = max(p.names[n] ?: 0L, at)
            p.words = emptySet()
        }

        /** Those who answer [query], best first. [contacts]: the phone's own names for addresses it found for the same words. */
        fun find(query: String, contacts: Map<String, String> = emptyMap(), now: Long = System.currentTimeMillis(), most: Int = 20): List<Pair<String, String?>> {
            val asked = words(query)
            if (asked.isEmpty()) return emptyList()
            class Hit(val p: Person, val name: String?, val rank: Double, val auto: Boolean)
            val hits = people.values.mapNotNull { p ->
                if (p.words.isEmpty()) p.words = (p.names.keys + p.address).flatMapTo(HashSet()) { words(it) }
                val contact = contacts[p.address]
                val whole = asked.all { it in p.words }
                if (contact == null && !whole && !asked.all { w -> p.words.any { it.startsWith(w) } }) return@mapNotNull null
                val days = max(0.0, (now - p.last) / 86_400_000.0)
                val rank = (if (whole) 10 else 0) + 12 * ln(1.0 + p.mails) / ln(2.0) * max(0.2, 0.5.pow(days / 365)) + 40 * 0.5.pow(days / 45)
                val auto = noReply(p.address)
                // (of the many names of a noreply address, the one that was asked for)
                val fits = if (!auto) null else p.names.filterKeys { n -> words(n).let { ws -> asked.all { w -> ws.any { it.startsWith(w) } } } }.maxByOrNull { it.value }?.key
                Hit(p, contact ?: fits ?: p.names.maxByOrNull { it.value }?.key, rank, auto)
            }.sortedWith(compareBy<Hit> { it.auto }.thenByDescending { it.rank })
            val out = hits.toMutableList()
            // one person's addresses: the best place any of them earned goes to the one last used; none rides up past others
            hits.indices.filter { !hits[it].auto && personKey(hits[it].name) != null }.groupBy { personKey(hits[it].name) }.values.forEach { at ->
                at.map { hits[it] }.sortedByDescending { it.p.last }.forEachIndexed { n, h -> out[at[n]] = h }
            }
            return out.take(most).map { it.p.address to it.name }
        }
    }

    private val NOREPLY = Regex("noreply|donotreply|dontreply|notreply|nichtantworten|nepasrepondre")
    private val MACHINE = setOf("mailer", "daemon", "postmaster", "bounce", "bounces", "notification", "notifications", "notify", "automated", "automailer")

    /** An address no one reads. It writes under a new name each time (a booking site: every property), so it is suggested
     *  after everyone else, however many its mails (Jim, 2026-12-17). The desktop's rule: EumailSearch.sys.mjs `noReply`. */
    fun noReply(address: String): Boolean = words(address.substringBefore('@')).let { w -> NOREPLY.containsMatchIn(w.joinToString("")) || w.any { it in MACHINE } }

    private val MARKS = Regex("\\p{M}+")
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

    fun words(text: String): List<String> =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(MARKS, "")
            .replace("ø", "o").replace("ł", "l").replace("đ", "d").replace("ß", "ss").replace("æ", "ae").replace("œ", "oe")
            .split(NOT_WORD).filter { it.isNotEmpty() }

    private fun personKey(name: String?): String? = name?.let { words(it) }?.takeIf { it.size > 1 }?.sorted()?.joinToString(" ")
}
