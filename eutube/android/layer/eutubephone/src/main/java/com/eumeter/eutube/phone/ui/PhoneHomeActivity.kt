package com.eumeter.eutube.phone.ui

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.core.Card
import com.eumeter.eutube.phone.core.HomeModel
import com.eumeter.eutube.phone.core.HomeState
import com.eumeter.eutube.phone.core.PhoneData
import com.eumeter.eutube.phone.core.Arrangement
import com.eumeter.eutube.phone.core.OpenIn
import com.eumeter.eutube.phone.core.Place
import com.eumeter.eutube.phone.core.Section
import com.eumeter.eutube.phone.core.Shape
import com.eumeter.eutube.phone.core.Source
import com.eumeter.eutube.phone.core.SourceKind
import com.eumeter.eutube.phone.core.SourceModel
import com.eumeter.eutube.phone.core.SourceState
import com.eumeter.eutube.phone.core.Sources
import com.eumeter.eutube.phone.core.Together
import com.eumeter.eutube.phone.core.TogetherModel
import com.eumeter.eutube.phone.data.PhoneStore
import com.eumeter.eutube.phone.data.SmartTubeData
import com.eumeter.eutube.phone.data.WebFetch
import com.eumeter.eutube.phone.ui.Look.show

/**
 * eutube on a phone: home. A bar (the name, refresh, search), the places as chips, the first of
 * them home itself with every place as a tile (core/Together.kt, ui/TogetherView), and the
 * open section's shelves from SmartTube's data layer: rows that scroll sideways, or one grid when
 * the section is a single run of videos. Every rule is core/HomeModel; this only draws its state.
 * After YouTube's sections come the person's own sources (core/Sources.kt, core/SourceModel), each
 * a chip like the rest, and a last chip to add or arrange them.
 *
 * It is the app's launcher entry. On a TV, or anything without a touch screen, it hands over at
 * once to SmartTube's own interface, which is made for a remote.
 */
class PhoneHomeActivity : Activity() {
    private lateinit var model: HomeModel
    private lateinit var list: RecyclerView
    private lateinit var spinner: ProgressBar
    private lateinit var message: TextView
    private lateinit var again: TextView
    private lateinit var signIn: TextView
    /** Whether an account was signed in when home was last drawn: back from signing in, the open place is asked again. */
    private var wasSignedIn = false
    private lateinit var data: PhoneData
    private lateinit var outside: TextView
    private lateinit var chips: LinearLayout
    private lateinit var films: View
    private lateinit var sources: Sources
    private lateinit var sourceModel: SourceModel
    /** The source open instead of one of YouTube's sections; null while a section is. */
    private var openSource: Source? = null
    private var section = Section.HOME
    /** The section open was opened by the app's start, not by a tap: an empty signed-out Home may then give way (Blanks.startInstead). */
    private var startedHere = false
    private lateinit var store: PhoneStore
    private lateinit var arrangement: Arrangement
    private lateinit var inside: TextView
    /** How the open place draws its shelves (core/Arrangement.kt); the person's choice per place. */
    private var shape = Shape.AUTO
    private var nothingShown = false
    /** Home itself is open: every place as a tile. */
    private var together = false
    /** The open place was opened from its tile: Back goes to the tiles and not out of eutube. */
    private var fromTiles = false
    private lateinit var tiles: TogetherModel
    private lateinit var tileAdapter: TogetherAdapter
    private var arrangedAs: String? = null
    private val shelves = ShelfAdapter(::play) { model.reachedEnd(it) }
    private lateinit var grid: CardAdapter
    private var showingGrid = false
    private var showingFaces = false
    private var hiddenSeen = 0

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        if (isTv(this)) {
            startActivity(Intent().setClassName(packageName, TV_ENTRY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
            return
        }
        com.eumeter.eutube.phone.data.PhoneHub.hidden(this)      // what the person hid is left out of every list from the first one drawn
        grid = CardAdapter(wide = true, cardWidth = ViewGroup.LayoutParams.MATCH_PARENT, onOpen = ::play)
        setContentView(build())
        data = dataFor(this)
        wasSignedIn = data.signedIn()
        model = HomeModel(data, ::draw)
        store = PhoneStore(this)
        sources = Sources(store)
        arrangement = Arrangement(store)
        arrangedAs = store.read(Arrangement.KEY)
        sourceModel = SourceModel(fetchOverride ?: WebFetch, ::drawSource)
        tiles = TogetherModel(data, fetchOverride ?: WebFetch) { key -> list.post { tileAdapter.changed(key) } }      // posted: a tile may answer while the list is being laid out
        tileAdapter = TogetherAdapter(tiles, TileActs(open = { openPlace(it, visit = true); fromTiles = true }, play = ::play, again = { tiles.again(it) }, arrange = { arrange() }, signIn = { PhoneSignInActivity.open(this) }, say = ::say, nameOf = ::nameOf))
        val shown = arrangement.shown(sources.list)
        val savedKey = if (saved?.getBoolean(KEY_TOGETHER) == true) Arrangement.ALL else saved?.getString(KEY_SOURCE)?.let { "s:$it" } ?: saved?.getString(KEY_SECTION)?.let { "y:$it" }
        openPlace(shown.firstOrNull { it.key == savedKey } ?: shown.firstOrNull())
        fromTiles = saved?.getBoolean(KEY_FROM_TILES) == true
        startedHere = saved == null && openSource == null && !nothingShown && !together   // a fresh start only, never a screen coming back
    }

    /** A place of home as the person arranged it; null when they hid every one. */
    private fun openPlace(place: Place?, visit: Boolean = false) {
        nothingShown = place == null
        together = place?.together == true
        fromTiles = false
        shape = place?.shape ?: Shape.AUTO
        when {
            together -> { model.close(); sourceModel.close(); openSource = null; drawChips(); drawTogether() }
            place?.source != null -> { open(place.source); if (visit) visit(place.source) }
            place?.section != null -> open(place.section)
            else -> { model.close(); sourceModel.close(); openSource = null; drawChips(); drawNothing() }
        }
    }

    private fun nameOf(place: Place): String = place.source?.name ?: getString(if (place.together) R.string.eutubephone_together else SECTION_NAMES.getValue(place.section!!))

    /** Home as tiles: what they are now; each asks for its own contents as it comes on screen. */
    private fun drawTogether() {
        spinner.show(false); message.show(false); again.show(false); signIn.show(false); outside.show(false); inside.show(false); list.show(true)
        val shown = arrangement.shown(sources.list)
        val signed = data.signedIn(); val follows = data.follows()
        tileAdapter.show(Together.tiles(shown, signed, follows), Together.asksToSignIn(shown, signed, follows))
        if (list.adapter === tileAdapter) return
        showingGrid = false
        val columns = Together.columns(resources.configuration.screenWidthDp)
        list.setPadding(Look.dp(this, 7), 0, Look.dp(this, 7), Look.dp(this, 24))
        list.layoutManager = GridLayoutManager(this, columns).apply { spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() { override fun getSpanSize(position: Int) = tileAdapter.span(position, spanCount) } }
        list.adapter = tileAdapter
    }

    /** What a tile with nothing in it says. */
    private fun say(place: Place, state: com.eumeter.eutube.phone.core.TileState): String = when (state) {
        is com.eumeter.eutube.phone.core.TileState.Empty -> state.blank?.let { PhoneSignInActivity.say(this, it, nameOf(place)) } ?: getString(R.string.eutubephone_nothing_here)
        is com.eumeter.eutube.phone.core.TileState.Failed -> if (state.offline) getString(R.string.eutubephone_blank_offline) else getString(R.string.eutubephone_failed_said, nameOf(place), state.message)
        else -> place.source?.address.orEmpty()
    }

    private fun drawNothing() {
        spinner.show(false); list.show(false); again.show(false); signIn.show(false); outside.show(false); inside.show(false)
        message.show(true)
        message.text = getString(R.string.eutubephone_all_hidden)
    }

    /** A page source tapped: it opens where the person said that source opens; "ask" leaves both buttons on screen. */
    private fun visit(source: Source) {
        if (source.kind != SourceKind.PAGE) return
        when (source.open) {
            OpenIn.HERE -> PhonePageActivity.open(this, source.address, source.name)
            OpenIn.BROWSER -> Look.openOutside(this, source.address)
            // Asked each time: a small chooser, and nothing opens until the person chose.
            OpenIn.ASK -> android.app.AlertDialog.Builder(this).setTitle(source.name)
                .setItems(arrayOf<CharSequence>(getString(R.string.eutubephone_open_in_eutube), getString(R.string.eutubephone_open_in_my_browser))) { _, which ->
                    if (which == 0) PhonePageActivity.open(this, source.address, source.name) else Look.openOutside(this, source.address)
                }.show()
        }
    }

    private fun open(wanted: Section) {
        startedHere = false
        sourceModel.close()
        openSource = null
        section = wanted
        drawChips()
        model.open(wanted)
    }

    private fun open(source: Source) {
        model.close()
        openSource = source
        drawChips()
        sourceModel.open(source)
    }

    /** Back from the sources screen: the list may have changed under the chips, or under what is open. */
    override fun onResume() {
        super.onResume()
        films.show(com.eumeter.eutube.films.FilmShelf(this).ready)
        if (!::sources.isInitialized) return
        // Back from signing in or out: what YouTube gives this place is another thing now.
        val signed = data.signedIn()
        if (signed != wasSignedIn) { wasSignedIn = signed; tiles.refresh(); if (together) drawTogether() else if (openSource == null && !nothingShown) model.refresh() }
        val before = sources.list
        sources = Sources(store)
        board?.fill()                                 // back from the list screen: the tiles as they now are
        // Back from settings: videos shown again there are back in the lists.
        if (hiddenSeen != com.eumeter.eutube.phone.data.PhoneHub.hidden(this).list.size) { hiddenSeen = com.eumeter.eutube.phone.data.PhoneHub.hidden(this).list.size; grid.changed(); shelves.notifyDataSetChanged(); tileAdapter.notifyDataSetChanged() }
        val arranged = store.read(Arrangement.KEY)
        if (sources.list == before && arranged == arrangedAs) return
        arrangedAs = arranged
        // Whom the person follows may have changed with the sources: those tiles are asked again.
        if (sources.list != before) tiles.refresh()
        // What is open stays open if it is still shown, as it now is; otherwise the first place shown.
        val shown = arrangement.shown(sources.list)
        val key = if (together) Arrangement.ALL else openSource?.let { Arrangement.key(it) } ?: Arrangement.key(section)
        val still = shown.firstOrNull { it.key == key }?.takeIf { !nothingShown }
        if (still != null && still.together) { drawChips(); drawTogether() }
        else if (still != null && still.source == openSource && still.shape == shape) drawChips() else openPlace(still ?: shown.firstOrNull())
    }

    // ── arranging home, on home ──
    private var board: ArrangeBoard? = null
    private var undo: UndoChip? = null

    /** Left for another screen, which may arrange too: what the chip held is not the last change any more. */
    override fun onPause() { undo?.forget(); super.onPause() }

    /** Home becomes a board of tiles, one per place, until Done (ui/ArrangeBoard). */
    private fun arrange() {
        if (board != null) return
        val chip = undo ?: UndoChip(this) { was ->
            arrangement.restore(was)
            val open = board
            if (open != null) open.fill() else onResume()     // after Done: home as it was
        }.also { undo = it }
        val made = ArrangeBoard(this, arrangement, { sources.list }, ::nameOf, changed = chip::offer) { arranged() }
        board = made
        addContentView(made, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        made.post { made.fill() }
    }

    private fun arranged() {
        val made = board ?: return
        board = null
        (made.parent as? ViewGroup)?.removeView(made)
        onResume()                                    // home as it now is arranged
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() { val made = board; when {
        made != null -> made.back()
        fromTiles && !together -> openPlace(arrangement.shown(sources.list).firstOrNull { it.together } ?: arrangement.shown(sources.list).firstOrNull())
        else -> super.onBackPressed()
    } }

    private fun refresh() { if (together) { tiles.refresh(); drawTogether() } else if (openSource != null) sourceModel.refresh() else model.refresh() }

    private fun build(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true }

        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Look.dp(context, 16), 0, Look.dp(context, 4), 0) }
        // The name in plain type: there is no eutube mark yet.
        bar.addView(Look.text(this, 20f).apply { text = applicationInfo.loadLabel(packageManager); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        // For whoever set films up; the others find it in Settings, and their bar stays as it is.
        films = Look.icon(this, R.drawable.eutubephone_film, R.string.eutubephone_films_browse) { PhoneFilmsActivity.open(this) }
        bar.addView(films)
        bar.addView(Look.icon(this, R.drawable.eutubephone_tv, R.string.eutubephone_play_on_tv) { startActivity(Intent(this, PhoneRemoteActivity::class.java)) })
        bar.addView(Look.icon(this, R.drawable.eutubephone_refresh, R.string.eutubephone_refresh) { refresh() })
        bar.addView(Look.icon(this, R.drawable.eutubephone_search, R.string.eutubephone_search) { startActivity(Intent(this, PhoneSearchActivity::class.java)) })
        val gear = FrameLayout(this)
        gear.addView(Look.icon(this, R.drawable.eutubephone_settings, R.string.eutubephone_settings) { quickMenu(gear) })
        bar.addView(gear)
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(this, 48)))

        chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(Look.dp(context, 12), Look.dp(context, 4), Look.dp(context, 12), Look.dp(context, 8)) }
        root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val body = FrameLayout(this)
        list = RecyclerView(this).apply { clipToPadding = false; setPadding(0, 0, 0, Look.dp(context, 24)) }
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(view: RecyclerView, dx: Int, dy: Int) {
                val manager = view.layoutManager as? GridLayoutManager ?: return
                // More of a grid is more of its one shelf; a grid made of several shelves (the person's choice) shows what arrived.
                if (showingGrid && openSource == null && (model.state as? HomeState.Shown)?.shelves?.size == 1 && manager.findLastVisibleItemPosition() >= grid.itemCount - 4) model.reachedEnd(0)
            }
        })
        body.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        spinner = ProgressBar(this)
        body.addView(spinner, FrameLayout.LayoutParams(Look.dp(this, 40), Look.dp(this, 40), Gravity.CENTER))
        val stack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(Look.dp(context, 32), 0, Look.dp(context, 32), 0) }
        message = Look.text(this, 16f, R.color.eutubephone_text_muted).apply { gravity = Gravity.CENTER; setTextIsSelectable(true) }
        again = Look.button(this, getString(R.string.eutubephone_try_again)) { refresh() }
        outside = Look.button(this, getString(R.string.eutubephone_open_in_browser)) { openSource?.let { Look.openOutside(this, it.address) } }
        outside.show(false)
        inside = Look.button(this, getString(R.string.eutubephone_open_here)) { openSource?.let { PhonePageActivity.open(this, it.address, it.name) } }
        inside.show(false)
        signIn = Look.button(this, getString(R.string.eutubephone_sign_in)) { PhoneSignInActivity.open(this) }
        signIn.show(false)
        stack.addView(message)
        stack.addView(signIn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Look.dp(this@PhoneHomeActivity, 16) })
        stack.addView(again, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Look.dp(this@PhoneHomeActivity, 16) })
        stack.addView(inside, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Look.dp(this@PhoneHomeActivity, 16) })
        stack.addView(outside, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Look.dp(this@PhoneHomeActivity, 12) })
        body.addView(stack, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    /** The gear drops the family's quick menu down, as every family app's does: what is reached for often, then the whole settings. */
    private fun quickMenu(anchor: View) {
        val menu = android.widget.PopupMenu(this, anchor)
        fun add(text: Int, act: () -> Unit) = menu.menu.add(text).apply { setOnMenuItemClickListener { act(); true } }
        val watched = com.eumeter.eutube.phone.data.Watched(this)
        val all = com.eumeter.eutube.phone.core.EndMode.ALL
        add(R.string.eutubephone_arrange_title) { arrange() }
        add(R.string.eutubephone_sources_title) { startActivity(Intent(this, PhoneSourcesActivity::class.java)) }
        add(R.string.eutubephone_set_autoplay) { watched.endMode = if (watched.endMode == all) com.eumeter.eutube.phone.core.EndMode.PAUSE else all }
            .apply { isCheckable = true; isChecked = watched.endMode == all }
        add(R.string.eutubephone_open_settings) { startActivity(Intent(this, PhoneSettingsActivity::class.java)) }
        menu.show()
    }

    /** YouTube's sections, then the person's sources in their order, then the chip that adds and arranges them. */
    private fun drawChips() {
        chips.removeAllViews()
        fun add(chip: View) = chips.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Look.dp(this@PhoneHomeActivity, 8); topMargin = Look.dp(this@PhoneHomeActivity, 6); bottomMargin = Look.dp(this@PhoneHomeActivity, 6) })
        val arrange = { arrange() }
        for (place in arrangement.shown(sources.list)) {
            val on = !nothingShown && (if (place.together) together else if (together) false else if (place.source != null) openSource?.id == place.source.id else openSource == null && place.section == section)
            val label = nameOf(place)
            // A tap opens the place (a page source again opens its page); holding any chip arranges home.
            add(Look.chip(this, label, on) { if (!on || place.source?.kind == SourceKind.PAGE) openPlace(place, visit = true) }.apply { setOnLongClickListener { arrange(); true } })
        }
        add(Look.chip(this, "+", false) { startActivity(Intent(this, PhoneSourcesActivity::class.java)) }.apply { contentDescription = getString(R.string.eutubephone_sources_title) })
        // behind the gear once home has been arranged; said here until then, so it is found
        if (arrangedAs == null) add(Look.chip(this, getString(R.string.eutubephone_arrange_title), false) { arrange() })
    }

    private fun draw(state: HomeState) {
        if (openSource != null || nothingShown || together) return
        if (state !is HomeState.Loading && startedHere) {
            startedHere = false
            val instead = (state as? HomeState.Empty)?.let { com.eumeter.eutube.phone.core.Blanks.startInstead(section, it.blank, tapped = false) }
            // only to a section the person has on their home (one they hid is not opened for them)
            if (instead != null && arrangement.shown(sources.list).any { it.section == instead }) { open(instead); return }
        }
        outside.show(false); inside.show(false)
        spinner.show(state is HomeState.Loading)
        message.show(state is HomeState.Empty || state is HomeState.Failed)
        // An empty or failed place says why and offers what can be done about it (core/Blank.kt); never a bare blank.
        val steps = (state as? HomeState.Empty)?.blank?.steps.orEmpty()
        again.show(state is HomeState.Failed || com.eumeter.eutube.phone.core.Step.TRY_AGAIN in steps)
        signIn.show(com.eumeter.eutube.phone.core.Step.SIGN_IN in steps)
        list.show(state is HomeState.Shown)
        when (state) {
            is HomeState.Shown -> if (section == Section.CREATORS || Arrangement.asGrid(shape, state.shelves.size, state.arriving)) drawGrid(if (state.shelves.size == 1) state.shelves[0].cards else com.eumeter.eutube.phone.core.newCards(emptyList(), state.shelves.flatMap { it.cards })) else drawRows(state)
            is HomeState.Empty -> message.text = PhoneSignInActivity.say(this, state.blank, getString(SECTION_NAMES.getValue(section)))
            is HomeState.Failed -> message.text = if (state.offline) getString(R.string.eutubephone_blank_offline) else getString(R.string.eutubephone_failed_said, getString(SECTION_NAMES.getValue(section)), state.message)
            HomeState.Loading -> Unit
        }
    }

    /** One of the person's sources: its entries as one grid of cards, or what can be said and done instead. */
    private fun drawSource(state: SourceState) {
        val source = openSource ?: return
        signIn.show(false)
        spinner.show(state is SourceState.Loading)
        list.show(state is SourceState.Shown)
        message.show(state !is SourceState.Loading && state !is SourceState.Shown)
        again.show(state is SourceState.Failed)
        outside.show(state is SourceState.Failed || state is SourceState.NotAFeed || state is SourceState.Page)
        inside.show(state is SourceState.NotAFeed || state is SourceState.Page)
        when (state) {
            is SourceState.Shown -> drawGrid(state.cards)
            SourceState.Empty -> message.text = getString(R.string.eutubephone_nothing_here)
            SourceState.NotAFeed -> message.text = getString(R.string.eutubephone_not_a_feed, source.address)
            is SourceState.Failed -> message.text = state.message
            SourceState.Page -> message.text = getString(R.string.eutubephone_page_source, source.name, source.address)
            SourceState.Loading -> Unit
        }
    }

    private fun drawRows(state: HomeState.Shown) {
        if (showingGrid || list.adapter !== shelves) {
            showingGrid = false
            list.setPadding(0, 0, 0, Look.dp(this, 24))
            list.layoutManager = LinearLayoutManager(this)
            list.adapter = shelves
        }
        shelves.show(state.shelves)
    }

    private fun drawGrid(cards: List<Card>) {
        val faces = cards.firstOrNull()?.isChannel == true
        if (!showingGrid || list.adapter !== grid || faces != showingFaces) {
            showingGrid = true; showingFaces = faces
            list.setPadding(0, 0, 0, Look.dp(this, 24))
            list.layoutManager = GridLayoutManager(this, columns())
            list.adapter = grid
        }
        grid.show(cards)
    }

    /** As many columns as fit at a card's comfortable width: one on a phone held upright, more turned or on a tablet. */
    private fun columns(): Int = (resources.configuration.screenWidthDp / (if (showingFaces) 104 else 300)).coerceAtLeast(1)

    override fun onConfigurationChanged(config: Configuration) {
        super.onConfigurationChanged(config)
        (list.layoutManager as? GridLayoutManager)?.let { it.spanCount = if (together) Together.columns(resources.configuration.screenWidthDp) else columns(); it.spanSizeLookup.invalidateSpanIndexCache() }
    }

    private fun play(card: Card) = if (card.isChannel) PhoneChannelActivity.open(this, card.channelId!!, card.title) else PhonePlayerActivity.open(this, card)

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        if (::model.isInitialized) { out.putString(KEY_SECTION, section.name); out.putBoolean(KEY_TOGETHER, together); out.putBoolean(KEY_FROM_TILES, fromTiles); openSource?.let { out.putString(KEY_SOURCE, it.id) } }
    }

    override fun onDestroy() {
        if (::model.isInitialized) { model.close(); sourceModel.close(); tiles.close() }
        super.onDestroy()
    }

    companion object {
        private const val KEY_SECTION = "section"
        private const val KEY_SOURCE = "source"
        private const val KEY_TOGETHER = "together"
        private const val KEY_FROM_TILES = "fromTiles"
        /** SmartTube's own start, by name: this module is below theirs and cannot name the class. */
        const val TV_ENTRY = "com.liskovsoft.smartyoutubetv2.tv.ui.main.SplashActivity"

        private val SECTION_NAMES = mapOf(
            Section.HOME to R.string.eutubephone_section_home, Section.FOLLOWING to R.string.eutubephone_section_following,
            Section.CREATORS to R.string.eutubephone_section_creators, Section.HISTORY to R.string.eutubephone_section_history, Section.TRENDING to R.string.eutubephone_section_trending,
            Section.MUSIC to R.string.eutubephone_section_music, Section.NEWS to R.string.eutubephone_section_news,
            Section.GAMING to R.string.eutubephone_section_gaming, Section.LIVE to R.string.eutubephone_section_live,
            Section.SPORTS to R.string.eutubephone_section_sports)

        fun sectionName(section: Section): Int = SECTION_NAMES.getValue(section)

        /** A fake can be put here by a test or a preview; null = SmartTube's services. */
        @JvmStatic var dataOverride: PhoneData? = null
        fun dataFor(context: Context): PhoneData = dataOverride ?: SmartTubeData(context)
        /** The same for the person's own sources; null = the network. */
        @JvmStatic var fetchOverride: com.eumeter.eutube.phone.core.SourceFetch? = null

        /** A TV, a TV box, or a screen that cannot be touched: SmartTube's remote-driven interface is the right one. */
        fun isTv(context: Context): Boolean {
            val pm = context.packageManager
            val mode = (context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)?.currentModeType
            return mode == Configuration.UI_MODE_TYPE_TELEVISION || pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) || !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
        }
    }
}
