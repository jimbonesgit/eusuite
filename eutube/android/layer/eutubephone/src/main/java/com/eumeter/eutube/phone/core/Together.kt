package com.eumeter.eutube.phone.core

/** How much of home's grid a tile takes: one column, the whole width with a row that scrolls sideways, or two columns with four cards. */
enum class TileSize { SMALL, WIDE, LARGE }

/** What one tile of home shows. */
sealed class TileState {
    object Loading : TileState()
    data class Shown(val cards: List<Card>) : TileState()
    /** Nothing to show and why; [blank] null for one of the person's own sources, which has only "nothing here". */
    data class Empty(val blank: Blank?) : TileState()
    data class Failed(val message: String, val offline: Boolean) : TileState()
    /** A page: there is nothing to list, only to open. */
    object Page : TileState()
}

/**
 * Home as one page of tiles (Jim, 2026-12-04: "a customizable home grid for like recommended,
 * followed creators, so on"; eutube/docs/home-grid.md): a tile for each place the person shows,
 * in their order, at the size they gave it. These are the rules; ui/TogetherView draws them.
 */
object Together {
    /** A tile asks for no more once it holds this many: the rest is in the place itself, one tap away. */
    const val ENOUGH = 12

    /** What a tile is before the person changes it. */
    fun suggested(section: Section?): TileSize = when (section) {
        Section.HOME -> TileSize.LARGE
        Section.FOLLOWING, Section.CREATORS -> TileSize.WIDE
        else -> TileSize.SMALL
    }

    /** Two columns on a phone held upright, more as there is room. Always even, so a large tile is never cut. */
    fun columns(widthDp: Int): Int = (widthDp / 300).coerceAtLeast(1) * 2

    fun span(size: TileSize, columns: Int): Int = when (size) {
        TileSize.SMALL -> 1
        TileSize.LARGE -> 2.coerceAtMost(columns)
        TileSize.WIDE -> columns
    }

    /** What only an account fills; the two about following are also filled by channels followed in eutube itself. */
    private fun waitsForAccount(place: Place, follows: Boolean): Boolean = when (place.section) {
        Section.HOME, Section.HISTORY -> true
        Section.FOLLOWING, Section.CREATORS -> !follows
        else -> false
    }

    /** The tiles of home. Signed out, what only an account fills is not drawn empty: one line says it once ([asksToSignIn]). */
    fun tiles(shown: List<Place>, signedIn: Boolean, follows: Boolean): List<Place> =
        shown.filter { !it.together && (signedIn || !waitsForAccount(it, follows)) }

    fun asksToSignIn(shown: List<Place>, signedIn: Boolean, follows: Boolean): Boolean =
        !signedIn && shown.any { !it.together && waitsForAccount(it, follows) }
}

/**
 * The tiles' contents. A tile is asked for when it comes on screen ([seen]) and not before, once,
 * until the person refreshes; it stops asking as soon as it has enough to show.
 */
class TogetherModel(private val data: PhoneData, private val fetch: SourceFetch, private val onChange: (String) -> Unit) {
    private val states = HashMap<String, TileState>()
    private val sections = HashMap<String, HomeModel>()
    private val feeds = HashMap<String, SourceModel>()

    fun state(key: String): TileState = states[key] ?: TileState.Loading

    fun seen(place: Place) {
        if (place.together || place.key in states) return
        states[place.key] = TileState.Loading
        ask(place)
    }

    /** One tile asked again. */
    fun again(place: Place) { drop(place.key); seen(place); onChange(place.key) }

    /** Everything is forgotten; each tile on screen is asked again as it is drawn. */
    fun refresh() { for (key in states.keys.toList()) drop(key) }

    fun close() = refresh()

    private fun drop(key: String) {
        states.remove(key)
        sections.remove(key)?.close()
        feeds.remove(key)?.close()
    }

    private fun ask(place: Place) {
        val key = place.key
        if (place.source != null) {
            feeds[key] = SourceModel(fetch) { state -> if (key in states) set(key, of(state)) }
            feeds.getValue(key).open(place.source)
            return
        }
        val section = place.section ?: return
        var mine: HomeModel? = null
        var done = false
        val model = HomeModel(data) { state ->
            if (!done && key in states) {
                val shown = of(state)
                if (state is HomeState.Shown && state.arriving && (shown as TileState.Shown).cards.size >= Together.ENOUGH) { done = true; mine?.close() }
                set(key, shown)
            }
        }
        mine = model
        sections[key] = model
        model.open(section)
        if (done) model.close()             // it answered at once, before there was anything to cancel
    }

    private fun set(key: String, next: TileState) {
        if (states[key] == next) return
        states[key] = next
        onChange(key)
    }

    private fun of(state: HomeState): TileState = when (state) {
        HomeState.Loading -> TileState.Loading
        is HomeState.Shown -> TileState.Shown(newCards(emptyList(), state.shelves.flatMap { it.cards }).take(Together.ENOUGH))
        is HomeState.Empty -> TileState.Empty(state.blank)
        is HomeState.Failed -> TileState.Failed(state.message, state.offline)
    }

    private fun of(state: SourceState): TileState = when (state) {
        SourceState.Loading -> TileState.Loading
        is SourceState.Shown -> TileState.Shown(state.cards.take(Together.ENOUGH))
        SourceState.Empty -> TileState.Empty(null)
        is SourceState.Failed -> TileState.Failed(state.message, offline = !data.online())
        SourceState.NotAFeed, SourceState.Page -> TileState.Page
    }
}
