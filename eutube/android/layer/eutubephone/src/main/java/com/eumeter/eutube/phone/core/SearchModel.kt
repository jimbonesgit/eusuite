package com.eumeter.eutube.phone.core

/** What the search screen shows under its field. */
sealed class SearchState {
    /** Typing: suggestions for what is in the field (none while it is empty). */
    data class Typing(val suggestions: List<String> = emptyList()) : SearchState()
    data class Loading(val query: String) : SearchState()
    data class Results(val query: String, val cards: List<Card>, val arriving: Boolean) : SearchState()
    data class Empty(val query: String) : SearchState()
    data class Failed(val query: String, val message: String) : SearchState()
}

/**
 * Search's rules: suggestions follow the field and only the latest text is answered; a submitted
 * search replaces them; results arrive in batches as one list without repeats.
 */
class SearchModel(private val data: PhoneData, private val onChange: (SearchState) -> Unit) {
    var state: SearchState = SearchState.Typing()
        private set
    /** The search whose results are shown or loading; null while typing. */
    var query: String? = null
        private set

    private var typed = 0
    private var asked = 0
    private var suggesting: Cancel = Cancel.NONE
    private var searching: Cancel = Cancel.NONE

    /** The field's text changed. */
    fun type(text: String) {
        suggesting.cancel(); suggesting = Cancel.NONE
        searching.cancel(); searching = Cancel.NONE
        asked++
        query = null
        val mine = ++typed
        val wanted = text.trim()
        if (wanted.isEmpty()) {
            set(SearchState.Typing())
            return
        }
        // What was suggested stays until the new answer comes, so the list does not blink per key.
        if (state !is SearchState.Typing) set(SearchState.Typing())
        suggesting = data.suggestions(wanted) { found ->
            if (mine == typed && query == null) set(SearchState.Typing(found.map { it.trim() }.filter { it.isNotEmpty() }.distinct()))
        }
    }

    /** Enter, the search key, or a suggestion tapped. Returns false when there was nothing to search for. */
    fun submit(text: String): Boolean {
        val wanted = text.trim()
        if (wanted.isEmpty()) return false
        suggesting.cancel(); suggesting = Cancel.NONE
        searching.cancel()
        typed++
        val mine = ++asked
        query = wanted
        val cards = ArrayList<Card>()
        set(SearchState.Loading(wanted))
        searching = data.search(
            wanted,
            onBatch = { batch ->
                if (mine == asked) {
                    for (shelf in batch) cards += newCards(cards, shelf.cards)
                    if (cards.isNotEmpty()) set(SearchState.Results(wanted, cards.toList(), arriving = true))
                }
            },
            onError = { message ->
                if (mine == asked) set(if (cards.isEmpty()) SearchState.Failed(wanted, message) else SearchState.Results(wanted, cards.toList(), arriving = false))
            },
            onDone = {
                if (mine == asked) set(if (cards.isEmpty()) SearchState.Empty(wanted) else SearchState.Results(wanted, cards.toList(), arriving = false))
            },
        )
        return true
    }

    fun retry() {
        query?.let { submit(it) }
    }

    fun close() {
        suggesting.cancel(); searching.cancel()
        typed++; asked++
    }

    private fun set(next: SearchState) {
        state = next
        onChange(next)
    }
}
