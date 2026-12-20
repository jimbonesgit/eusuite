package com.eumeter.eutube.phone.ui

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.eumeter.eutube.films.Film
import com.eumeter.eutube.films.FilmAnswer
import com.eumeter.eutube.films.FilmOpen
import com.eumeter.eutube.films.FilmShelf
import com.eumeter.eutube.films.FilmWords
import com.eumeter.eutube.films.Place
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.core.Card
import com.eumeter.eutube.phone.core.SearchModel
import com.eumeter.eutube.phone.core.SearchState
import com.eumeter.eutube.phone.core.Shelf
import com.eumeter.eutube.phone.ui.Look.show

/**
 * Search: a field, suggestions while typing, results as cards. The rules are core/SearchModel.
 * Over YouTube's results, when the person set it up: the films and series of that name on the
 * services they have (common's films/), each opening in its service's own app.
 */
class PhoneSearchActivity : Activity() {
    private lateinit var model: SearchModel
    private lateinit var field: EditText
    private lateinit var clear: View
    private lateinit var list: RecyclerView
    private lateinit var spinner: ProgressBar
    private lateinit var message: TextView
    private lateinit var again: TextView
    private val suggestions = LineAdapter(::pick)
    private val results = CardAdapter(wide = true, cardWidth = ViewGroup.LayoutParams.MATCH_PARENT) { PhonePlayerActivity.open(this, it) }
    private var settingText = false
    private lateinit var stack: LinearLayout
    private val films by lazy { FilmsView(this, ::openFilm) }
    private var filmsFor: String? = null
    private var asking: FilmShelf.Asked? = null

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        com.eumeter.eutube.phone.data.PhoneHub.hidden(this)
        setContentView(build())
        model = SearchModel(PhoneHomeActivity.dataFor(this), ::draw)
        draw(model.state)
        saved?.getString(KEY_QUERY)?.let { setField(it); model.submit(it) }
    }

    private fun build(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Look.dp(context, 4), 0, Look.dp(context, 4), 0) }
        bar.addView(Look.icon(this, R.drawable.eutubephone_back, R.string.eutubephone_back) { finish() })
        field = EditText(this).apply {
            hint = getString(R.string.eutubephone_search_hint)
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = null
            setTextColor(Look.color(context, R.color.eutubephone_text))
            setHintTextColor(Look.color(context, R.color.eutubephone_text_muted))
            textSize = 17f
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    clear.show(!s.isNullOrEmpty())
                    if (!settingText) model.type(s?.toString().orEmpty())
                }
            })
            setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_SEARCH) { search(text.toString()); true } else false }
        }
        bar.addView(field, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        clear = Look.icon(this, R.drawable.eutubephone_clear, R.string.eutubephone_clear, R.color.eutubephone_text_muted) { field.setText(""); keyboard(true) }
        clear.show(false)
        bar.addView(clear)
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(this, 48)))
        root.addView(View(this).apply { setBackgroundColor(Look.color(context, R.color.eutubephone_outline)) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(this, 1)))

        val body = FrameLayout(this)
        list = RecyclerView(this).apply { clipToPadding = false; setPadding(0, 0, 0, Look.dp(context, 24)) }
        body.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        spinner = ProgressBar(this)
        body.addView(spinner, FrameLayout.LayoutParams(Look.dp(this, 40), Look.dp(this, 40), Gravity.CENTER_HORIZONTAL).apply { topMargin = Look.dp(this@PhoneSearchActivity, 48) })
        stack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(Look.dp(context, 32), Look.dp(context, 48), Look.dp(context, 32), 0) }
        message = Look.text(this, 16f, R.color.eutubephone_text_muted).apply { gravity = Gravity.CENTER; setTextIsSelectable(true) }
        again = Look.button(this, getString(R.string.eutubephone_try_again)) { model.retry() }
        stack.addView(message)
        stack.addView(again, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Look.dp(this@PhoneSearchActivity, 16) })
        body.addView(stack, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun pick(suggestion: String) { setField(suggestion); search(suggestion) }

    private fun search(text: String) { if (model.submit(text)) keyboard(false) }

    /** One question to the catalogue per search submitted; typing again takes the films away. */
    private fun filmsFollow(query: String?) {
        if (query == filmsFor) return
        filmsFor = query
        asking?.stop(); asking = null
        results.head = null
        if (query == null) return
        asking = FilmShelf(this).search(query) { answer ->
            // Most searches are not for a film: none found is not said, only a catalogue that gave no answer.
            if (answer is FilmAnswer.Found && answer.films.isEmpty()) return@search
            films.show(answer)
            results.head = films
            draw(model.state)
            (list.layoutManager as? LinearLayoutManager)?.let { if (it.findFirstVisibleItemPosition() <= 1) list.scrollToPosition(0) }
        }
    }

    private fun openFilm(film: Film) {
        fun open(place: Place) { FilmWords.after(this, place, FilmOpen.open(this, place))?.let { android.widget.Toast.makeText(this, it, android.widget.Toast.LENGTH_LONG).show() } }
        film.places.singleOrNull()?.let { open(it); return }
        Sheet.show(this, film.title, film.places.map { place -> Sheet.Row(getString(com.liskovsoft.smartyoutubetv2.common.R.string.eutube_films_open_in, place.service.name)) { open(place) } })
    }

    private fun setField(text: String) {
        settingText = true
        field.setText(text); field.setSelection(text.length)
        settingText = false
    }

    private fun keyboard(show: Boolean) {
        val keys = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        if (show) { field.requestFocus(); keys.showSoftInput(field, 0) } else { keys.hideSoftInputFromWindow(field.windowToken, 0); field.clearFocus() }
    }

    private fun draw(state: SearchState) {
        filmsFollow(model.query)
        val withFilms = results.head != null
        spinner.show(state is SearchState.Loading)
        message.show(state is SearchState.Empty || state is SearchState.Failed)
        again.show(state is SearchState.Failed)
        list.show(state is SearchState.Typing || state is SearchState.Results || withFilms)
        // YouTube still loading, empty or failed under films already found: what is said of it stands below them.
        val below = if (withFilms && state !is SearchState.Results) films.heightIn(list.width) else 0
        stack.translationY = below.toFloat(); spinner.translationY = below.toFloat()
        when (state) {
            is SearchState.Typing -> {
                if (list.adapter !== suggestions) { list.layoutManager = LinearLayoutManager(this); list.adapter = suggestions }
                suggestions.show(state.suggestions)
            }
            is SearchState.Results -> {
                showGrid()
                results.show(state.cards)
            }
            is SearchState.Empty -> message.text = getString(R.string.eutubephone_no_results, state.query)
            is SearchState.Failed -> message.text = state.message
            is SearchState.Loading -> Unit
        }
        if (withFilms && state !is SearchState.Results && state !is SearchState.Typing) { showGrid(); results.show(emptyList()) }
    }

    private fun showGrid() {
        if (list.adapter === results) return
        list.layoutManager = GridLayoutManager(this, columns()).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() { override fun getSpanSize(position: Int) = if (results.isHead(position)) spanCount else 1 }
        }
        list.adapter = results
    }

    private fun columns(): Int = (resources.configuration.screenWidthDp / 300).coerceAtLeast(1)

    override fun onConfigurationChanged(config: Configuration) {
        super.onConfigurationChanged(config)
        (list.layoutManager as? GridLayoutManager)?.spanCount = columns()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        model.query?.let { out.putString(KEY_QUERY, it) }
    }

    override fun onDestroy() {
        asking?.stop()
        model.close()
        super.onDestroy()
    }

    private companion object { const val KEY_QUERY = "query" }
}

/** The films found, as one row of cards that scrolls sideways; or, in their place, a line that says why there are none. */
internal class FilmsView(context: Context, private val onOpen: (Film) -> Unit) : LinearLayout(context) {
    private var found: Map<String, Film> = emptyMap()
    private val row = ShelfView(context, onOpen = { card -> found[card.videoId]?.let(onOpen) }, onEnd = { })
    private val said = Look.text(context, 14f, R.color.eutubephone_text_muted).apply { setPadding(Look.dp(context, 16), Look.dp(context, 12), Look.dp(context, 16), Look.dp(context, 4)); setTextIsSelectable(true) }

    init {
        orientation = VERTICAL
        addView(said, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun show(answer: FilmAnswer) {
        val films = (answer as? FilmAnswer.Found)?.films.orEmpty()
        found = films.associateBy { "film:" + it.id }
        row.show(films.isNotEmpty()); said.show(films.isEmpty())
        val name = context.getString(com.liskovsoft.smartyoutubetv2.common.R.string.eutube_films)
        if (answer is FilmAnswer.Failed) said.text = name + ": " + FilmWords.trouble(context, answer.why)
        row.bind(Shelf(name, films.map { film ->
            Card(videoId = "film:" + film.id, title = film.title, subtitle = FilmWords.line(context, film), thumbnail = film.picture, link = film.places.first().link, description = film.overview, fromSource = true)
        }), 0)
    }

    fun heightIn(width: Int): Int {
        if (width <= 0) return 0
        measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        return measuredHeight
    }
}
