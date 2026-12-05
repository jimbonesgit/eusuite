package com.eumeter.eutube.phone.core

/** What the home screen shows. */
sealed class HomeState {
    object Loading : HomeState()
    data class Shown(
        val shelves: List<Shelf>,
        /** More shelves are still arriving. */
        val arriving: Boolean,
        /** Shelves (by place) whose next part is being fetched. */
        val extending: Set<Int> = emptySet(),
    ) : HomeState() {
        /** One untitled-or-lone shelf, all arrived, is shown as a grid; several are rows. */
        val asGrid: Boolean get() = !arriving && shelves.size == 1
    }
    object Empty : HomeState()
    data class Failed(val message: String) : HomeState()
}

/**
 * The home screen's rules: which section is open, shelves arriving in batches, more of a shelf,
 * refresh, and never showing an answer to a question that is no longer being asked.
 */
class HomeModel(private val data: PhoneData, private val onChange: (HomeState) -> Unit) {
    var section: Section = Section.HOME
        private set
    var state: HomeState = HomeState.Loading
        private set

    private var asked = 0                      // the load whose answers are still wanted
    private var loading: Cancel = Cancel.NONE
    private val extending = HashMap<Int, Cancel>()

    fun open(section: Section) {
        this.section = section
        load()
    }

    fun refresh() = load()

    private fun load() {
        stop()
        val mine = ++asked
        val shelves = ArrayList<Shelf>()
        set(HomeState.Loading)
        loading = data.shelves(
            section,
            onBatch = { batch ->
                if (mine == asked) {
                    for (shelf in batch) add(shelves, shelf)
                    if (shelves.isNotEmpty()) set(HomeState.Shown(shelves.toList(), arriving = true))
                }
            },
            onError = { message ->
                // What already arrived stays on screen; only a load that showed nothing fails.
                if (mine == asked) set(if (shelves.isEmpty()) HomeState.Failed(message) else HomeState.Shown(shelves.toList(), arriving = false))
            },
            onDone = {
                if (mine == asked) set(if (shelves.isEmpty()) HomeState.Empty else HomeState.Shown(shelves.toList(), arriving = false))
            },
        )
    }

    /** A shelf with nothing playable is not shown; a titled shelf sent again continues the one shown. */
    private fun add(shelves: MutableList<Shelf>, shelf: Shelf) {
        if (shelf.cards.isEmpty()) return
        val at = if (shelf.title.isNullOrBlank()) -1 else shelves.indexOfFirst { it.title == shelf.title }
        if (at < 0) shelves.add(shelf.copy(cards = newCards(emptyList(), shelf.cards)))
        else shelves[at] = shelves[at].let { it.copy(cards = it.cards + newCards(it.cards, shelf.cards), hasMore = shelf.hasMore, handle = shelf.handle) }
    }

    /** The end of shelf [index] came into view. */
    fun reachedEnd(index: Int) {
        val shown = state as? HomeState.Shown ?: return
        val shelf = shown.shelves.getOrNull(index) ?: return
        if (!shelf.hasMore || index in extending) return
        val mine = asked
        fun finish(next: Shelf?) {
            if (mine != asked) return   // the section changed meanwhile: its own bookkeeping was already cleared
            extending.remove(index)
            val now = state as? HomeState.Shown ?: return
            val old = now.shelves.getOrNull(index) ?: return
            val added = next?.let { newCards(old.cards, it.cards) }.orEmpty()
            // Nothing new = the end, whatever the data layer says: asking again would loop.
            val grown = old.copy(cards = old.cards + added, hasMore = next != null && next.hasMore && added.isNotEmpty(), handle = next?.handle ?: old.handle)
            set(now.copy(shelves = now.shelves.toMutableList().also { it[index] = grown }, extending = extending.keys.toSet()))
        }
        extending[index] = Cancel.NONE
        set(shown.copy(extending = extending.keys.toSet()))
        val cancel = data.more(shelf, onResult = { finish(it) }, onError = { finish(null) })
        if (index in extending) extending[index] = cancel
    }

    /** The screen is going away. */
    fun close() {
        stop()
        asked++
    }

    private fun stop() {
        loading.cancel(); loading = Cancel.NONE
        extending.values.forEach { it.cancel() }; extending.clear()
    }

    private fun set(next: HomeState) {
        state = next
        onChange(next)
    }
}
