package com.eumeter.eutube.phone.core

/** Fetches an address as text. The real one is data/WebFetch; the tests answer by hand. */
interface SourceFetch {
    /** [onResult]: the text, and the address it finally came from (after redirects). */
    fun get(address: String, onResult: (text: String, from: String) -> Unit, onError: (String) -> Unit): Cancel
}

/** What is shown when one of the person's sources is open on home. */
sealed class SourceState {
    object Loading : SourceState()
    data class Shown(val title: String?, val cards: List<Card>) : SourceState()
    /** A feed with nothing in it. */
    object Empty : SourceState()
    /** The address answered, with something that is not a feed and names none. Its page can still be opened. */
    object NotAFeed : SourceState()
    data class Failed(val message: String) : SourceState()
    /** A source kept as a page: there is nothing to load, only to open. */
    object Page : SourceState()
}

/**
 * Showing one source: fetch its address, read it as a feed; when it is a web page that names its
 * feed, fetch that instead (once); never show an answer to a source that is no longer open.
 */
class SourceModel(private val fetch: SourceFetch, private val onChange: (SourceState) -> Unit) {
    var source: Source? = null
        private set
    var state: SourceState = SourceState.Loading
        private set

    private var asked = 0
    private var asking: Cancel = Cancel.NONE

    fun open(source: Source) {
        this.source = source
        load()
    }

    fun refresh() { if (source != null) load() }

    private fun load() {
        val source = source ?: return
        asking.cancel()
        val mine = ++asked
        if (source.kind == SourceKind.PAGE) { set(SourceState.Page); return }
        set(SourceState.Loading)
        ask(source, source.address, mine, mayFollow = true)
    }

    private fun ask(source: Source, address: String, mine: Int, mayFollow: Boolean) {
        asking = fetch.get(address,
            onResult = { text, from ->
                if (mine == asked) {
                    val feed = Feeds.parse(text, from)
                    val named = if (feed == null && mayFollow) Feeds.discover(text, from)?.takeIf { it != address && it != from } else null
                    when {
                        feed != null -> Feeds.cards(feed, source).let { set(if (it.isEmpty()) SourceState.Empty else SourceState.Shown(feed.title, it)) }
                        named != null -> ask(source, named, mine, mayFollow = false)
                        else -> set(SourceState.NotAFeed)
                    }
                }
            },
            onError = { message -> if (mine == asked) set(SourceState.Failed(message)) })
    }

    /** The screen is going away, or home went back to one of YouTube's sections. */
    fun close() {
        asking.cancel(); asking = Cancel.NONE
        asked++
        source = null
    }

    private fun set(next: SourceState) {
        state = next
        onChange(next)
    }
}
