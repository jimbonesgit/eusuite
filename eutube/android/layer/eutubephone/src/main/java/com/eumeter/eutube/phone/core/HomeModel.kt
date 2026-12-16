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
    /** Nothing to show, with why and what can be done (core/Blank.kt): never a bare blank. */
    data class Empty(val blank: Blank) : HomeState()
    /** [offline]: the phone had no connection when it failed. */
    data class Failed(val message: String, val offline: Boolean = false) : HomeState()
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

    /** The channel shown instead of a section (the channel screen); null on home. */
    var channelId: String? = null
        private set

    fun open(section: Section) {
        this.section = section
        channelId = null
        load()
    }

    /** A channel's own shelves, by the same rules as a section's. */
    fun openChannel(channelId: String) {
        this.channelId = channelId
        load()
    }

    fun refresh() = load()

    private fun load() {
        stop()
        val mine = ++asked
        val shelves = ArrayList<Shelf>()
        var leftOut = 0                        // things that came and are not videos
        val channel = channelId
        set(HomeState.Loading)
        val onBatch: (List<Shelf>) -> Unit = { batch ->
                if (mine == asked) {
                    for (shelf in batch) { leftOut += shelf.leftOut; add(shelves, shelf) }
                    if (shelves.isNotEmpty()) set(HomeState.Shown(shelves.toList(), arriving = true))
                }
        }
        val onError: (String) -> Unit = { message ->
            // What already arrived stays on screen; only a load that showed nothing fails.
            if (mine == asked) set(if (shelves.isEmpty()) HomeState.Failed(message, offline = !data.online()) else HomeState.Shown(shelves.toList(), arriving = false))
        }
        val onDone: () -> Unit = {
            if (mine == asked) set(if (shelves.isEmpty()) HomeState.Empty(Blanks.of(if (channel != null) null else section, data.signedIn(), data.online(), leftOut, data.follows())) else HomeState.Shown(shelves.toList(), arriving = false))
        }
        loading = if (channel != null) data.channel(channel, onBatch, onError, onDone) else data.shelves(section, onBatch, onError, onDone)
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
