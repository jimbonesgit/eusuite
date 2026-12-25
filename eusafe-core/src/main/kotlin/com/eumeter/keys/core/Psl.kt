package com.eumeter.keys.core

/**
 * THE PUBLIC SUFFIX LIST, carried inside eusafe (2026-12-15, docs/EUSAFE.md
 * §14.10): which endings of a host name are "public" (com, co.uk, github.io:
 * anyone can register under them), so that a passkey made for one site is
 * never usable by its neighbour under the same ending.
 *
 * A SNAPSHOT ([DATE]), read from this module's own resources. Never fetched:
 * eusafe has no network. An ending that became public after that day is not
 * known here, and two sites under it count as one site's subdomains until a
 * newer eusafe carries a newer list; where a browser asks (the desktop), the
 * browser's own, newer list has already said no before eusafe is asked.
 *
 * Used for passkeys, and since 2026-12-15 (docs/EUSAFE.md §14.12) for where
 * a PASSWORD may go as well ([Matching.sameSite]): the hand list of 43
 * endings that stood in for it there is gone.
 *
 * The algorithm is the list's own (publicsuffix.org/list): a host's public
 * suffix is its longest ending that matches a rule; `*.ck` matches any one
 * label before `ck`; `!www.ck` is an exception that prevails and gives the
 * rule's ending without its first label; with no rule, the last label.
 * Hosts are compared as lower-case ASCII (a name in another alphabet in its
 * `xn--` form, as a browser gives it); the list's own such rules are turned
 * into that form when read.
 */
object Psl {
    /** The day of the list this eusafe carries. */
    const val DATE = "2026-01-29"
    const val RESOURCE = "public_suffix_list.dat"

    private class Rules(val exact: Set<String>, val wildcard: Set<String>, val exception: Set<String>)

    private val rules: Rules by lazy {
        val text = Psl::class.java.getResourceAsStream(RESOURCE)?.use { String(it.readBytes(), Charsets.UTF_8) }
            ?: throw IllegalStateException("eusafe's copy of the public suffix list is missing from this build")
        parse(text)
    }

    /** How many rules were read (the tests hold this to the file). */
    val size: Int get() = rules.exact.size + rules.wildcard.size + rules.exception.size

    private fun parse(text: String): Rules {
        val exact = HashSet<String>(16384); val wildcard = HashSet<String>(); val exception = HashSet<String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("//")) continue
            val rule = line.substringBefore(' ')
            when {
                rule.startsWith("!") -> ascii(rule.substring(1))?.let { exception += it }
                rule.startsWith("*.") -> ascii(rule.substring(2))?.let { wildcard += it }
                else -> ascii(rule)?.let { exact += it }
            }
        }
        return Rules(exact, wildcard, exception)
    }

    private fun ascii(name: String): String? = runCatching { java.net.IDN.toASCII(name, java.net.IDN.ALLOW_UNASSIGNED).lowercase() }.getOrNull()?.takeIf { it.isNotEmpty() }

    /**
     * The public suffix of [host] (lower-case ASCII labels with single dots between; anything else gives null):
     * never empty, and the whole host when the host is itself one.
     */
    fun publicSuffix(host: String): String? {
        if (!isName(host)) return null
        return suffixOf(host.split('.'))
    }

    /**
     * THE SITE OF A HOST THAT IS NOT A NAME AS [isName] HAS IT, FOR SHOWING ONLY (2026-12-25, docs/EUSAFE.md
     * §14.48): a label with "_", a letter outside a-z, or more than 63 characters. Such hosts are real (an
     * underscore on a home network, a name in its own script) and eusafe's sheets must still say whose page it
     * is by its END. The suffix is found by the same rules, label by label, whatever the labels' letters; where
     * no rule fits it is the last label. NEVER USED TO MATCH: [registrable] stays strict, and no login is offered
     * by this. Null: empty labels, or the host is no more than a suffix.
     */
    fun siteByLabels(host: String): String? {
        val labels = host.split('.')
        if (labels.size < 2 || labels.any { it.isEmpty() }) return null
        val suffix = suffixOf(labels)
        if (suffix == host) return null
        return host.removeSuffix(".$suffix").substringAfterLast('.') + "." + suffix
    }

    private fun suffixOf(labels: List<String>): String {
        val r = rules
        // an exception prevails over every other rule: the suffix is the rule without its first label
        for (i in labels.indices) if (labels.subList(i, labels.size).joinToString(".") in r.exception) return labels.subList(i + 1, labels.size).joinToString(".")
        for (i in labels.indices) {
            val candidate = labels.subList(i, labels.size).joinToString(".")
            if (candidate in r.exact) return candidate
            if (i + 1 < labels.size && labels.subList(i + 1, labels.size).joinToString(".") in r.wildcard) return candidate
        }
        return labels.last()
    }

    fun isPublicSuffix(host: String): Boolean = publicSuffix(host) == host

    /** The registrable domain of [host]: its public suffix and one label more; null for a public suffix itself, or no name. */
    fun registrable(host: String): String? {
        val suffix = publicSuffix(host) ?: return null
        if (suffix == host) return null
        val rest = host.removeSuffix(".$suffix")
        return rest.substringAfterLast('.') + "." + suffix
    }

    /** A host name as this file compares them: labels of a-z, 0-9 and "-" (not at either end), 1 to 63 long, 253 in all, lower case. */
    fun isName(host: String): Boolean {
        if (host.isEmpty() || host.length > 253) return false
        for (label in host.split('.')) {
            if (label.isEmpty() || label.length > 63 || label.startsWith("-") || label.endsWith("-")) return false
            if (!label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }) return false
        }
        return true
    }
}
