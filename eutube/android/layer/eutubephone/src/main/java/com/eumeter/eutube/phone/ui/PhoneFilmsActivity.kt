package com.eumeter.eutube.phone.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.eumeter.eutube.films.Film
import com.eumeter.eutube.films.FilmAnswer
import com.eumeter.eutube.films.FilmAsk
import com.eumeter.eutube.films.FilmAsks
import com.eumeter.eutube.films.FilmOpen
import com.eumeter.eutube.films.FilmShelf
import com.eumeter.eutube.films.FilmWords
import com.eumeter.eutube.films.Place
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.core.Card
import com.eumeter.eutube.phone.ui.Look.show
import com.liskovsoft.smartyoutubetv2.common.R as Shared

/**
 * What is on the services the person has, to look around in (Jim, 2026-12-20: "browsing around
 * what one has access to … so a user can see their options"). It opens on what is popular there.
 * What is asked stands as chips; words typed at the top ("animated films from the 90s") become the
 * same chips, so what was understood is seen and changed. Words that say no kind are a title.
 */
class PhoneFilmsActivity : Activity() {
    private lateinit var shelf: FilmShelf
    private var ask = FilmAsk()
    /** The title looked up, while that is what is shown. */
    private var title: String? = null
    private var films: List<Film> = emptyList()
    private var next: String? = null
    private var asked: FilmShelf.Asked? = null
    private var loading = false

    private lateinit var field: EditText
    private lateinit var sorts: LinearLayout
    private lateinit var genres: LinearLayout
    private lateinit var grid: RecyclerView
    private lateinit var spinner: ProgressBar
    private lateinit var said: LinearLayout
    private lateinit var message: TextView
    private lateinit var setUp: TextView
    private lateinit var again: TextView
    private val cards = CardAdapter(wide = true, cardWidth = ViewGroup.LayoutParams.MATCH_PARENT) { card -> films.firstOrNull { PRE + it.id == card.videoId }?.let { openFilm(this, it) } }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        com.eumeter.eutube.phone.data.PhoneHub.hidden(this)
        shelf = FilmShelf(this)
        setContentView(build())
        saved?.getString(KEY_WORDS)?.let { field.setText(it) }
    }

    private var started = false
    override fun onResume() {
        super.onResume()
        // The first time, and after the setting up.
        if (!started || films.isEmpty() && !loading) { started = true; if (field.text.isNotBlank()) understand() else load() }
    }

    private fun dp(value: Int) = Look.dp(this, value)

    private fun build(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(4), dp(12), dp(4)) }
        top.addView(Look.icon(this, R.drawable.eutubephone_back, R.string.eutubephone_back) { finish() })
        // The family's one search field (SearchField). Films are looked for by ordinary words, so the keyboard may suggest.
        // The words are sent by the keyboard's Search key, a real keyboard's Enter, or the action key of a TV's keyboard
        // (OK on the field brings that keyboard up); the Search button that stood after the field went on 2026-12-22 (Jim).
        val box = SearchField(this, getString(R.string.eutubephone_films_hint), InputType.TYPE_CLASS_TEXT)
        field = box.input.apply {
            setOnEditorActionListener { _, _, event -> if (event?.action != android.view.KeyEvent.ACTION_UP) understand(); true }   // a real keyboard's Enter is told twice
        }
        top.addView(box, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        fun strip() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(12), dp(4), dp(12), dp(4)) }.also { row ->
            root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        sorts = strip(); genres = strip()

        val body = FrameLayout(this)
        grid = RecyclerView(this).apply { clipToPadding = false; setPadding(dp(8), dp(4), dp(8), dp(24)); adapter = cards; layoutManager = GridLayoutManager(context, columns()) }
        grid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(view: RecyclerView, dx: Int, dy: Int) { if ((view.layoutManager as GridLayoutManager).findLastVisibleItemPosition() >= cards.itemCount - 4) more() }
        })
        body.addView(grid, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        spinner = ProgressBar(this)
        body.addView(spinner, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(48) })
        said = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(32), dp(48), dp(32), 0) }
        message = Look.text(this, 16f, R.color.eutubephone_text_muted).apply { gravity = Gravity.CENTER; setTextIsSelectable(true) }
        setUp = Look.button(this, getString(R.string.eutubephone_films_setup_open)) { startActivity(Intent(this, PhoneSettingsActivity::class.java)) }
        again = Look.button(this, getString(R.string.eutubephone_try_again)) { load() }
        fun under() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) }
        said.addView(message); said.addView(setUp, under()); said.addView(again, under())
        body.addView(said, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun columns() = maxOf(2, resources.configuration.screenWidthDp / 220)
    override fun onConfigurationChanged(now: android.content.res.Configuration) { super.onConfigurationChanged(now); (grid.layoutManager as GridLayoutManager).spanCount = columns() }

    // ── what is asked ──

    /** The words typed: a kind becomes the chips, anything else is a title. */
    private fun understand() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(field.windowToken, 0)
        val words = field.text.toString().trim()
        val heard = FilmAsks.hear(words, shelf.ticked)
        title = words.takeIf { it.isNotEmpty() && !heard.all }
        ask = if (heard.all) heard.ask else FilmAsk()
        load()
    }

    /** A chip pressed: the words typed no longer say what is asked, so they go. */
    private fun change(to: FilmAsk) { ask = to; title = null; field.setText(""); load() }

    private fun load() {
        asked?.stop(); films = emptyList(); next = null; loading = false
        cards.show(emptyList()); grid.scrollToPosition(0)
        drawChips()
        if (!shelf.ready) { draw(null); return }
        loading = true; draw(null)
        val name = title
        asked = if (name != null) shelf.search(name, ::answered) else shelf.browse(ask, null, ::answered)
    }

    private fun more() {
        val from = next ?: return
        if (loading) return
        loading = true; next = null
        asked = shelf.browse(ask, from, ::answered)
    }

    private fun answered(answer: FilmAnswer) {
        loading = false
        if (answer is FilmAnswer.Found) {
            films = (films + answer.films).distinctBy { it.id }; next = answer.next
            cards.show(films.map { Card(videoId = PRE + it.id, title = it.title, subtitle = FilmWords.line(this, it), thumbnail = it.picture, link = it.places.first().link, description = it.overview, fromSource = true) })
            // A page can hold little of what is ticked; the screen is filled all the same, three pages at most at a time.
            if (films.size < 8 && next != null && filling++ < 2) { more(); draw(null); return }
        }
        filling = 0
        draw((answer as? FilmAnswer.Failed)?.let { FilmWords.trouble(this, it.why) })
    }
    private var filling = 0

    private fun draw(trouble: String?) {
        val ready = shelf.ready
        spinner.show(loading && films.isEmpty())
        setUp.show(!ready); again.show(trouble != null && ready)
        message.text = when {
            !ready -> getString(R.string.eutubephone_films_setup)
            trouble != null -> trouble
            title != null -> getString(R.string.eutubephone_films_no_title, title)
            else -> getString(R.string.eutubephone_films_nothing)
        }
        said.show(!ready || !loading && films.isEmpty())
        grid.show(ready)
    }

    private fun chip(into: LinearLayout, label: String, on: Boolean, act: () -> Unit) = into.addView(Look.chip(this, label, on, act), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })

    private fun drawChips() {
        (sorts.parent as View).show(shelf.ready); (genres.parent as View).show(shelf.ready)
        sorts.removeAllViews(); genres.removeAllViews()
        val named = title == null
        if (ask != FilmAsk() || title != null) chip(sorts, getString(R.string.eutubephone_films_clear), false) { change(FilmAsk()) }
        for ((order, name) in listOf(FilmAsk.Order.POPULAR to R.string.eutubephone_films_popular, FilmAsk.Order.NEW to R.string.eutubephone_films_new, FilmAsk.Order.BEST to R.string.eutubephone_films_best))
            chip(sorts, getString(name), named && ask.order == order) { change(ask.copy(order = order, rating = if (order == FilmAsk.Order.BEST) 80 else null)) }
        for ((series, name) in listOf(false to R.string.eutubephone_films_films, true to R.string.eutubephone_films_series))
            chip(sorts, getString(name), ask.series == series) { change(ask.copy(series = if (ask.series == series) null else series)) }
        val years = years(ask)
        chip(sorts, years ?: getString(R.string.eutubephone_films_years), years != null) { chooseYears() }
        val spoken = ask.language?.let { code -> FilmAsks.LANGUAGES.firstOrNull { it.first == code }?.second ?: code }
        chip(sorts, spoken ?: getString(R.string.eutubephone_films_language), spoken != null) { chooseLanguage() }
        if (shelf.ticked.size > 1) {
            val on = shelf.ticked.filter { it.id in ask.services }.joinToString(", ") { it.name }
            chip(sorts, on.ifEmpty { getString(R.string.eutubephone_films_service) }, on.isNotEmpty()) { chooseService() }
        }
        if (ask.keyword.isNotEmpty()) chip(sorts, getString(R.string.eutubephone_films_about_word, ask.keyword), true) { change(ask.copy(keyword = "")) }
        // The ones chosen stand first, so they are seen without scrolling.
        for ((id, name) in FilmAsks.GENRES.sortedBy { it.first !in ask.genres }) {
            val on = id in ask.genres
            chip(genres, name, on) { change(ask.copy(genres = if (on) ask.genres - id else ask.genres + id, any = false)) }
        }
    }

    private fun years(a: FilmAsk): String? {
        val from = a.from; val to = a.to
        return when {
            from != null && to != null -> if (from == to) "$from" else if (from % 10 == 0 && to == from + 9) getString(R.string.eutubephone_films_decade, from) else "$from – $to"
            from != null -> getString(R.string.eutubephone_films_since, from)
            to != null -> getString(R.string.eutubephone_films_before, to + 1)
            else -> null
        }
    }

    private fun chooseYears() {
        val now = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        val all = listOf<Pair<Int?, Int?>>(null to null, now - 1 to null) + (now / 10 * 10 downTo 1950 step 10).map { it to it + 9 } + (null to 1949)
        Sheet.show(this, getString(R.string.eutubephone_films_years), all.map { (from, to) ->
            Sheet.Row(years(FilmAsk(from = from, to = to)) ?: getString(R.string.eutubephone_films_any), chosen = ask.from == from && ask.to == to) { change(ask.copy(from = from, to = to)) }
        })
    }

    private fun chooseLanguage() = Sheet.show(this, getString(R.string.eutubephone_films_language), (listOf<Pair<String?, String>>(null to getString(R.string.eutubephone_films_any)) + FilmAsks.LANGUAGES).map { (code, name) ->
        Sheet.Row(name, chosen = ask.language == code) { change(ask.copy(language = code)) }
    })

    private fun chooseService() {
        val rows = listOf(Sheet.Row(getString(R.string.eutubephone_films_all), chosen = ask.services.isEmpty()) { change(ask.copy(services = emptyList())) }) +
            shelf.ticked.map { one -> Sheet.Row(one.name, chosen = ask.services == listOf(one.id)) { change(ask.copy(services = listOf(one.id))) } }
        Sheet.show(this, getString(R.string.eutubephone_films_service), rows)
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putString(KEY_WORDS, field.text.toString()) }
    override fun onDestroy() { asked?.stop(); super.onDestroy() }

    companion object {
        private const val KEY_WORDS = "words"
        private const val PRE = "film:"

        fun open(context: Context) = Look.go(context, Intent(context, PhoneFilmsActivity::class.java))

        /** A film opened where it is: in its service's app here, or, with a TV paired, there; asked only when there is more than one way. */
        fun openFilm(activity: Activity, film: Film) {
            fun open(place: Place) { FilmWords.after(activity, place, FilmOpen.open(activity, place))?.let { android.widget.Toast.makeText(activity, it, android.widget.Toast.LENGTH_LONG).show() } }
            val tv = PhoneTvActivity.paired(activity)
            if (!tv) film.places.singleOrNull()?.let { open(it); return }
            val here = film.places.map { place -> Sheet.Row(activity.getString(Shared.string.eutube_films_open_in, place.service.name)) { open(place) } }
            val there = if (tv) film.places.map { place -> Sheet.Row(activity.getString(R.string.eutubephone_whole_film, place.service.name)) { PhoneTvActivity.film(activity, place) } } else emptyList()
            Sheet.show(activity, film.title, here + there)
        }
    }
}
