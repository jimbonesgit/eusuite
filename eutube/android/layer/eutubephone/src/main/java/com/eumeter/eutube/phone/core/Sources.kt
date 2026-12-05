package com.eumeter.eutube.phone.core

import java.net.URI

/**
 * What a source of the person's own is. FEED: an address that answers with a feed (RSS, Atom, a
 * podcast, a PeerTube channel, any site that publishes one); its items are shown as cards. PAGE:
 * any address at all; it is kept as a tile and opened where the person chose for it ([OpenIn]).
 */
enum class SourceKind { FEED, PAGE }

/** Where a page of a source opens: in eutube's own plain page view, in the person's browser, or asked each time. */
enum class OpenIn { HERE, BROWSER, ASK }

/**
 * A place the person put in beside YouTube. Nothing is listed until they add it, and eutube says
 * nothing about what an address is: it is theirs (eutube/docs/sources.md).
 */
data class Source(val id: String, val name: String, val address: String, val kind: SourceKind, val open: OpenIn = OpenIn.HERE)

/** The person's sources, in their order: add, change, take away, put back, move. Kept as text in a [TextStore]. */
class Sources(private val store: TextStore) {
    enum class Problem { ADDRESS, ALREADY }
    class Outcome(val source: Source?, val problem: Problem?)

    var list: List<Source> = load()
        private set

    /** [name] may be empty: the address's host is the name then. */
    fun add(name: String, address: String, kind: SourceKind, open: OpenIn = OpenIn.HERE): Outcome {
        val where = address(address) ?: return Outcome(null, Problem.ADDRESS)
        if (list.any { it.address == where }) return Outcome(null, Problem.ALREADY)
        val source = Source(newId(), nameFor(name, where), where, kind, open)
        save(list + source)
        return Outcome(source, null)
    }

    fun edit(id: String, name: String, address: String, kind: SourceKind, open: OpenIn? = null): Outcome {
        val old = list.firstOrNull { it.id == id } ?: return Outcome(null, null)
        val where = address(address) ?: return Outcome(null, Problem.ADDRESS)
        if (list.any { it.id != id && it.address == where }) return Outcome(null, Problem.ALREADY)
        val next = old.copy(name = nameFor(name, where), address = where, kind = kind, open = open ?: old.open)
        save(list.map { if (it.id == id) next else it })
        return Outcome(next, null)
    }

    /** Takes it away and says where it was, so "Undo" can [putBack] exactly there. Null when it is not in the list. */
    fun remove(id: String): Pair<Source, Int>? {
        val at = list.indexOfFirst { it.id == id }
        if (at < 0) return null
        val gone = list[at]
        save(list.filter { it.id != id })
        return gone to at
    }

    fun putBack(source: Source, at: Int) {
        if (list.any { it.id == source.id }) return
        save(list.toMutableList().also { it.add(at.coerceIn(0, it.size), source) })
    }

    /** One place earlier ([by] = -1) or later (+1); the ends hold. */
    fun move(id: String, by: Int) {
        val at = list.indexOfFirst { it.id == id }
        if (at < 0) return
        val to = (at + by).coerceIn(0, list.lastIndex)
        if (to == at) return
        save(list.toMutableList().also { it.add(to, it.removeAt(at)) })
    }

    fun find(id: String?): Source? = list.firstOrNull { it.id == id }

    /** Writes the list back as it was read: rows that were not sources, or whose address is not a web address, are gone. */
    fun rewrite() = save(list.filter { address(it.address) == it.address })

    /** Never an id used before, removed sources included: an undo puts a source back under its own id. */
    private fun newId(): String {
        val next = maxOf(store.read(KEY_LAST)?.toIntOrNull() ?: 0, list.mapNotNull { it.id.removePrefix("s").toIntOrNull() }.maxOrNull() ?: 0) + 1
        store.write(KEY_LAST, next.toString())
        return "s$next"
    }

    private fun load(): List<Source> = Rows.decode(store.read(KEY)).mapNotNull { row ->
        val id = row.getOrNull(0)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val where = row.getOrNull(2)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val kind = SourceKind.values().firstOrNull { it.name == row.getOrNull(3) } ?: SourceKind.FEED
        Source(id, row.getOrNull(1).orEmpty().ifEmpty { where }, where, kind, OpenIn.values().firstOrNull { it.name == row.getOrNull(4) } ?: OpenIn.HERE)
    }

    private fun save(next: List<Source>) {
        list = next
        store.write(KEY, Rows.encode(next.map { listOf(it.id, it.name, it.address, it.kind.name, it.open.name) }))
    }

    companion object {
        const val KEY = "sources"
        const val KEY_LAST = "sources.last"

        /**
         * An address as typed, made whole: "example.org/feed" gains https://. Only http and https
         * are taken, and there must be a host. Null when it is not an address. No address is
         * judged beyond that.
         */
        fun address(text: String): String? {
            val typed = text.trim()
            if (typed.isEmpty() || typed.any { it.isWhitespace() }) return null
            val scheme = Regex("^([A-Za-z][A-Za-z0-9+.-]*):").find(typed)?.groupValues?.get(1)?.lowercase()
            // "example.org:8080/feed" is a host and a port, not a scheme.
            val whole = if (scheme == null || (scheme != "http" && scheme != "https" && !typed.substring(scheme.length + 1).startsWith("//"))) "https://$typed" else typed
            return try {
                val uri = URI(whole)
                if ((uri.scheme.lowercase() == "http" || uri.scheme.lowercase() == "https") && !uri.host.isNullOrEmpty()) whole else null
            } catch (e: Exception) { null }
        }

        fun host(address: String): String = try { URI(address).host?.removePrefix("www.") ?: address } catch (e: Exception) { address }

        private fun nameFor(name: String, address: String): String = name.trim().ifEmpty { host(address) }
    }
}
