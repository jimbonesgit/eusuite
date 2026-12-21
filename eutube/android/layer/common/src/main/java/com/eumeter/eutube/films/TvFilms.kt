package com.eumeter.eutube.films

import android.content.Context
import com.liskovsoft.sharedutils.helpers.MessageHelpers
import com.liskovsoft.smartyoutubetv2.common.R
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter
import com.liskovsoft.smartyoutubetv2.common.utils.SimpleEditDialog
import com.liskovsoft.smartyoutubetv2.common.utils.Utils
import java.util.Locale

/**
 * Films and series on the TV: one row of SmartTube's own search, over YouTube's rows, and its
 * settings. The cards are SmartTube's [Video]s holding no video: [clicked] hears them first and
 * opens the service's app, so nothing of SmartTube's player ever meets one.
 */
object TvFilms {
    /** The row's id among the search's rows: the search puts this one over the others. */
    const val ROW = 0x65756669
    private const val MARK = "eutube-film:"
    private var asked: FilmShelf.Asked? = null
    /** The films of the row on screen, by the id their cards carry. */
    private var shown: Map<String, Film> = emptyMap()
    /** A trouble is said once while eutube runs, not over every search. */
    private val told = HashSet<FilmTrouble>()

    fun interface OnRow { fun row(group: VideoGroup) }

    @JvmStatic
    fun search(context: Context, title: String, onRow: OnRow) {
        stop()
        shown = emptyMap()
        asked = FilmShelf(context).search(title, answered(context, onRow))
    }

    /** The row's end was reached: what was browsed for has more. */
    @JvmStatic
    fun more(context: Context, onRow: OnRow) {
        val (ask, cursor) = further ?: return
        further = null
        asked = FilmShelf(context).browse(ask, cursor, answered(context, onRow))
    }

    private var further: Pair<FilmAsk, String>? = null

    private fun answered(context: Context, onRow: OnRow): (FilmAnswer) -> Unit = { answer ->
        when (answer) {
            is FilmAnswer.Failed -> if (told.add(answer.why)) MessageHelpers.showMessage(context, context.getString(R.string.eutube_films) + ": " + FilmWords.trouble(context, answer.why))
            is FilmAnswer.Found -> if (answer.films.isNotEmpty()) {
                val ask = answer.ask; val next = answer.next
                further = if (ask != null && next != null) ask to next else null
                shown = shown + answer.films.associateBy { MARK + it.id }
                val group = VideoGroup.from(ArrayList(answer.films.map { card(context, it) }))
                group.id = ROW
                group.title = context.getString(R.string.eutube_films)
                onRow.row(group)
            }
        }
    }

    /** A new search, or the screen gone: an answer still under way is not wanted. */
    @JvmStatic
    fun stop() { asked?.stop(); asked = null; further = null }

    private fun card(context: Context, film: Film) = Video().apply {
        playlistParams = MARK + film.id
        title = film.title
        secondTitle = FilmWords.line(context, film)
        description = film.overview
        cardImageUrl = film.picture
        bgImageUrl = film.picture
    }

    @JvmStatic
    fun isFilm(item: Video?): Boolean = item?.playlistParams?.startsWith(MARK) == true

    /** True when the card was a film's and is dealt with. */
    @JvmStatic
    fun clicked(context: Context, item: Video?): Boolean {
        if (!isFilm(item)) return false
        val film = shown[item!!.playlistParams] ?: return true
        film.places.singleOrNull()?.let { open(context, it); return true }
        val dialog = AppDialogPresenter.instance(context)
        for (place in film.places) dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.eutube_films_open_in, place.service.name)) { dialog.closeDialog(); open(context, place) })
        dialog.showDialog(film.title)
        return true
    }

    private fun open(context: Context, place: Place) { FilmWords.after(context, place, FilmOpen.open(context, place))?.let { MessageHelpers.showLongMessage(context, it) } }

    // ── its settings ──

    @JvmStatic
    fun appendButton(context: Context, dialog: AppDialogPresenter) {
        dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.eutube_films)) { choose(context) })
    }

    private fun choose(context: Context) {
        val shelf = FilmShelf(context)
        if (shelf.key.isEmpty()) show(context, shelf, emptyList(), null)
        else shelf.services { list, why -> show(context, shelf, list ?: shelf.ticked, why) }
    }

    private fun show(context: Context, shelf: FilmShelf, services: List<Service>, why: FilmTrouble?) {
        val dialog = AppDialogPresenter.instance(context)
        // Browsing starts as a search, so it is found here, in the search's own words, and by voice.
        if (shelf.ready) {
            val kinds = context.resources.getStringArray(R.array.eutube_films_kinds)
            dialog.appendStringsCategory(context.getString(R.string.eutube_films_browse), kinds.map { words ->
                UiOptionItem.from(words) { dialog.closeDialog(); com.liskovsoft.smartyoutubetv2.common.app.presenters.SearchPresenter.instance(context).startSearch(words) }
            })
        }
        if (why != null) dialog.appendSingleButton(UiOptionItem.from(FilmWords.trouble(context, why)) { choose(context) })
        if (services.isNotEmpty()) {
            val have = shelf.ticked.mapTo(HashSet()) { it.id }
            dialog.appendCheckedCategory(context.getString(R.string.eutube_films_services), services.map { service ->
                UiOptionItem.from(service.name, { option -> shelf.tick(service, option.isSelected) }, service.id in have)
            })
        }
        dialog.appendSingleButton(UiOptionItem.from(context.getString(if (shelf.key.isEmpty()) R.string.eutube_films_key_enter else R.string.eutube_films_key_change)) {
            SimpleEditDialog.show(context, context.getString(R.string.eutube_films_key), shelf.key) { typed ->
                val good = Films.key(typed).isNotEmpty()
                if (good) { shelf.key = typed; told.clear(); dialog.closeDialog(); choose(context) }
                good
            }
        })
        dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.eutube_films_key_get)) { Utils.openLink(context, Utils.toQrCodeLink(Films.KEY_PAGE)) })
        dialog.appendRadioCategory(context.getString(R.string.eutube_films_country) + ": " + FilmWords.country(shelf.country), FilmWords.countries(shelf.country).map { code ->
            UiOptionItem.from(FilmWords.country(code), { shelf.country = code; dialog.closeDialog(); choose(context) }, code == shelf.country)
        })
        dialog.appendLongTextCategory(context.getString(R.string.eutube_films_how), UiOptionItem.from(context.getString(R.string.eutube_films_about)))
        dialog.showDialog(context.getString(R.string.eutube_films))
    }
}

/** What is said of films, the same on the phone and on the TV. */
object FilmWords {
    fun line(context: Context, film: Film): String = Films.line(film, context.getString(if (film.series) R.string.eutube_films_series else R.string.eutube_films_film))

    fun trouble(context: Context, why: FilmTrouble): String = context.getString(when (why) {
        FilmTrouble.KEY_REFUSED -> R.string.eutube_films_key_refused
        FilmTrouble.USED_UP -> R.string.eutube_films_used_up
        FilmTrouble.NOT_ANSWERING -> R.string.eutube_films_not_answering
    })

    /** What has to be said after a film was opened; null when the app shows it and there is nothing to say. */
    fun after(context: Context, place: Place, done: FilmOpen.Done): String? = when (done) {
        FilmOpen.Done.TITLE, FilmOpen.Done.PAGE -> null
        FilmOpen.Done.APP -> context.getString(R.string.eutube_films_only_app, place.service.name)
        FilmOpen.Done.NO_APP -> context.getString(R.string.eutube_films_no_app, place.service.name)
    }

    fun country(code: String): String = if (code.isEmpty()) "?" else Locale("", code).getDisplayCountry(Locale.getDefault()).ifBlank { code.uppercase() }

    /** The one chosen first (until then the one this device is in); then the rest, by name, as a list of countries is read. */
    fun countries(chosen: String): List<String> {
        val rest = Locale.getISOCountries().map { it.lowercase() }.sortedWith(compareBy(java.text.Collator.getInstance()) { country(it) })
        return (listOf(chosen).filter { it.isNotEmpty() } + rest).distinct()
    }
}
