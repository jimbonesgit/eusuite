package com.eumeter.eutube.tv

import android.content.Context
import com.liskovsoft.mediaserviceinterfaces.ContentService
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.smartyoutubetv2.common.R
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.reactivex.Observable

/**
 * The TV's Home as rows the person chooses ([HomeRows]). Everything is SmartTube's own: each row is the same group
 * its section in the side list shows, so playing, holding, and going on to the next page work as they do there.
 * Signed out there is nobody followed and no history, and Home is SmartTube's as it was.
 */
object TvHome {
    private const val KEY = "eutube_tv_home_rows"

    private fun rows(context: Context) = HomeRows.read(AppPrefs.instance(context).getData(KEY)?.takeIf { it != "-" })

    private fun keep(context: Context, rows: List<HomeRows.Row>) = AppPrefs.instance(context).setData(KEY, HomeRows.write(rows) ?: "-")

    private fun signed() = YouTubeServiceManager.instance().signInService.isSigned

    @JvmStatic
    fun observe(context: Context, service: ContentService): Observable<List<MediaGroup>> {
        val app = context.applicationContext
        return Observable.defer {
            if (!signed()) return@defer service.homeObserve
            var failed: Throwable? = null
            var any = false
            // SmartTube takes unwanted shelves out of the very list it is handed, so each one is its own and can be changed.
            val home = service.homeObserve.cache()
            val parts = rows(app).map { row ->
                val part: Observable<List<MediaGroup>> = when (row) {
                    HomeRows.Row.RECOMMENDED -> home.take(1).map { ArrayList(it.take(1)) }
                    HomeRows.Row.MORE -> home.zipWith(Observable.range(0, Int.MAX_VALUE)) { l, i -> ArrayList(if (i == 0) l.drop(1) else l) }
                    HomeRows.Row.FOLLOWING -> service.subscriptionsObserve.map { arrayListOf(it) }
                    HomeRows.Row.CREATORS -> service.subscribedChannelsByNewContentObserve.map { arrayListOf(it) }
                    HomeRows.Row.HISTORY -> service.historyObserve.map { arrayListOf(it) }
                    HomeRows.Row.PLAYLISTS -> service.playlistRowsObserve.map { ArrayList(it) }
                }
                // One row that cannot be had leaves the others standing; the failure is said only when there is nothing.
                part.onErrorResumeNext { e: Throwable -> failed = e; Observable.empty() }
            }
            Observable.concatEager(parts)
                .doOnNext { l -> if (l.any { !it.isEmpty }) any = true }
                .concatWith(Observable.defer { val e = failed; if (e != null && !any) Observable.error(e) else Observable.empty<List<MediaGroup>>() })
        }
    }

    /** The name over a row of Home that is not YouTube's own shelf; null leaves YouTube's. */
    @JvmStatic
    fun title(context: Context, group: MediaGroup): String? = when (group.type) {
        MediaGroup.TYPE_SUBSCRIPTIONS -> context.getString(R.string.eutube_home_following)
        MediaGroup.TYPE_CHANNEL_UPLOADS -> context.getString(R.string.eutube_home_creators)
        MediaGroup.TYPE_HISTORY -> context.getString(R.string.header_history)
        else -> null
    }

    private fun name(row: HomeRows.Row) = when (row) {
        HomeRows.Row.RECOMMENDED -> R.string.eutube_home_recommended
        HomeRows.Row.FOLLOWING -> R.string.eutube_home_following
        HomeRows.Row.CREATORS -> R.string.eutube_home_creators
        HomeRows.Row.HISTORY -> R.string.header_history
        HomeRows.Row.PLAYLISTS -> R.string.header_playlists
        HomeRows.Row.MORE -> R.string.eutube_home_more
    }

    /** "What Home shows": held on Home in the side list, and in Settings > User interface. */
    @JvmStatic
    fun appendButton(context: Context, dialog: AppDialogPresenter) {
        dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.eutube_home_choose)) { choose(context) })
    }

    /** One entry per row, in Home's order and those taken off after; inside it, where the row stands. A choice closes it, and Home shows what it did. */
    private fun choose(context: Context) {
        val dialog = AppDialogPresenter.instance(context)
        val shown = rows(context)
        for (row in shown + (HomeRows.Row.values().toList() - shown.toSet())) {
            val at = shown.indexOf(row)
            fun option(text: String, place: Int?, on: Boolean) = UiOptionItem.from(text, { keep(context, HomeRows.put(shown, row, place)); dialog.closeDialog() }, on)
            val options = (0 until HomeRows.places(shown, row)).map { i -> option(context.getString(R.string.eutube_home_place, i + 1), i, at == i) } +
                option(context.getString(R.string.eutube_home_off), null, at < 0)
            val where = if (at < 0) context.getString(R.string.eutube_home_off) else context.getString(R.string.eutube_home_place, at + 1)
            dialog.appendRadioCategory("${context.getString(name(row))}: $where", options)
        }
        if (shown != HomeRows.SUGGESTED) dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.eutube_home_suggested)) {
            keep(context, HomeRows.SUGGESTED); dialog.closeDialog()
        })
        dialog.showDialog(context.getString(R.string.eutube_home_choose)) {
            if (rows(context) != shown) BrowsePresenter.instance(context).homeRowsChanged()
        }
    }
}
