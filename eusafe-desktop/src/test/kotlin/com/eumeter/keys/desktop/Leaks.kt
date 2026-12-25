package com.eumeter.keys.desktop

/**
 * AN ANSWER, WITHOUT THE ENTRIES' OWN NAMES, for a test that looks through it for something secret (2026-12-23). An
 * entry is named by 32 random letters and digits (0-9, a-f), new in every run, and an answer rightly carries them.
 * A short made-up secret made of digits (a card's "737", a PIN's "9731") turns up inside such a name by chance about
 * one run in thirty, and the test then said the answer carried the secret: it failed so on 2026-12-23 over the name
 * "9737c290…". A name is not a value: the names the vault really gave ([ids], read from the open vault by the test)
 * are taken out before the looking, each whole and nothing else. (Not "any long run of such letters": a card number
 * glued to other digits would be such a run, and a leak of it would have been hidden.)
 */
internal fun String.withoutIds(ids: Collection<String>): String {
    require(ids.all { Regex("[0-9a-f]{32}").matches(it) }) { "not the names of entries: $ids" }
    return ids.fold(this) { text, id -> text.replace(id, "(a name)") }
}

/** The names of every entry the vault has held while a test looked: kept through a lock, when the vault shows none. */
internal class SeenIds(private val now: () -> Collection<String>) {
    private val seen = LinkedHashSet<String>()
    // (an entry of eusafe's own keeping, what a device counts of its sealed files, is named another way and is no
    // name a browser is ever given: it is not among them)
    fun all(): Set<String> = synchronized(seen) { seen += now().filter { !it.startsWith("seals-") }; seen.toSet() }
}
