package com.eumeter.eutube.phone.data

import android.content.Context
import com.eumeter.eutube.phone.core.Cancel
import com.eumeter.eutube.phone.core.Card
import com.eumeter.eutube.phone.core.PhoneData
import com.eumeter.eutube.phone.core.Resume
import com.eumeter.eutube.phone.core.Section
import com.eumeter.eutube.phone.core.Shelf
import com.liskovsoft.mediaserviceinterfaces.ContentService
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.sharedutils.rx.OnError
import com.liskovsoft.sharedutils.rx.OnResult
import com.liskovsoft.sharedutils.rx.RxHelper
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData
import com.liskovsoft.smartyoutubetv2.common.proxy.ProxyManager
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.reactivex.Observable
import io.reactivex.disposables.Disposable

/**
 * [PhoneData] answered by SmartTube's own data layer (MediaServiceCore, through the same
 * ServiceManager its TV interface uses). Nothing of theirs is changed: this only asks and
 * translates what comes back into the phone interface's own small shapes.
 *
 * Their observables already work off the main thread and answer on it (RxHelper.setup).
 */
class SmartTubeData(context: Context) : PhoneData {
    private val app = context.applicationContext
    init { boot(app) }
    private val watched = Watched(context)
    private val accounts = SmartTubeAccounts(app)

    private val content: ContentService get() = YouTubeServiceManager.instance().contentService

    override fun shelves(section: Section, onBatch: (List<Shelf>) -> Unit, onError: (String) -> Unit, onDone: () -> Unit): Cancel {
        if (section == Section.FOLLOWING || section == Section.CREATORS) return following(section, onBatch, onError, onDone)
        val source: Observable<List<MediaGroup>> = when (section) {
            Section.HISTORY -> if (signedIn()) content.historyObserve.map { listOf(it) } else Observable.empty()
            Section.FOLLOWING, Section.CREATORS -> Observable.empty()      // above
            Section.HOME -> content.homeObserve
            Section.TRENDING -> content.trendingObserve
            Section.MUSIC -> content.musicObserve
            Section.NEWS -> content.newsObserve
            Section.GAMING -> content.gamingObserve
            Section.LIVE -> content.liveObserve
            Section.SPORTS -> content.sportsObserve
        }
        return groups(source, onBatch, onError, onDone)
    }

    /**
     * The channels the person follows, with the account and in eutube alike (the second need none:
     * their public feeds, which SmartTube's own service reads and puts newest first).
     */
    private fun following(section: Section, onBatch: (List<Shelf>) -> Unit, onError: (String) -> Unit, onDone: () -> Unit): Cancel {
        val mine = followed()
        val signed = signedIn()
        if (section == Section.CREATORS) {
            if (!signed) { if (mine.isNotEmpty()) onBatch(listOf(Shelf(null, mine))); onDone(); return Cancel.NONE }
            // the account's channels, those with something new first; then any followed only here
            val theirs = HashSet<String>()
            return ask(content.subscribedChannelsByNewContentObserve,
                { group -> group?.let { g -> shelf(g, null, channels = true).also { s -> s.cards.mapTo(theirs) { it.videoId } } }?.let { onBatch(listOf(it)) } },
                { error -> if (mine.isNotEmpty()) onBatch(listOf(Shelf(null, mine))); onError(say(error)) },
                { val more = mine.filter { it.videoId !in theirs }; if (more.isNotEmpty()) onBatch(listOf(Shelf(null, more))); onDone() })
        }
        val parts = ArrayList<Observable<List<MediaGroup>>>()
        if (signed) parts += content.subscriptionsObserve.map { listOf(it) }
        if (mine.isNotEmpty()) parts += content.getRssFeedObserve(*mine.map { it.videoId }.toTypedArray()).map { listOf(it) }
        if (parts.isEmpty()) { onDone(); return Cancel.NONE }
        return groups(Observable.concatDelayError(parts), onBatch, onError, onDone)
    }

    private fun followed(): List<Card> = com.eumeter.eutube.phone.core.Follow.channels(com.eumeter.eutube.phone.core.Sources(PhoneStore(app)).list)
    override fun follows(): Boolean = followed().isNotEmpty()

    override fun search(query: String, onBatch: (List<Shelf>) -> Unit, onError: (String) -> Unit, onDone: () -> Unit): Cancel =
        groups(content.getSearchObserve(query), onBatch, onError, onDone)

    override fun channel(channelId: String, onBatch: (List<Shelf>) -> Unit, onError: (String) -> Unit, onDone: () -> Unit): Cancel =
        groups(content.getChannelObserve(channelId), onBatch, onError, onDone)

    override fun suggestions(text: String, onResult: (List<String>) -> Unit): Cancel =
        ask(content.getSearchTagsObserve(text), { tags -> onResult(tags.orEmpty().filterNotNull()) }, { onResult(emptyList()) }, { })

    override fun more(shelf: Shelf, onResult: (Shelf?) -> Unit, onError: (String) -> Unit): Cancel {
        val group = shelf.handle as? MediaGroup ?: return Cancel.NONE.also { onResult(null) }
        var answered = false
        return ask(
            content.continueGroupObserve(group),
            { next -> answered = true; onResult(next?.let { shelf(it, shelf.title, channels = shelf.cards.firstOrNull()?.isChannel == true) }) },
            { error -> answered = true; onError(say(error)) },
            { if (!answered) onResult(null) })
    }

    private fun groups(source: Observable<List<MediaGroup>>, onBatch: (List<Shelf>) -> Unit, onError: (String) -> Unit, onDone: () -> Unit): Cancel =
        ask(source, { groups -> onBatch(groups.orEmpty().filterNotNull().map { shelf(it, it.title) }) }, { error -> onError(say(error)) }, onDone)

    private fun shelf(group: MediaGroup, title: String?, channels: Boolean = false): Shelf {
        val items = group.mediaItems.orEmpty().filterNotNull()
        val cards = if (channels) items.mapNotNull(::creator) else items.mapNotNull(::card)
        // What came and is not a video is counted, so an empty place can say so instead of saying nothing.
        return Shelf(title = title, cards = cards, hasMore = !group.nextPageKey.isNullOrEmpty(), handle = group, leftOut = items.size - cards.size)
    }

    override fun signedIn(): Boolean = accounts.signedIn()

    /** False only when the system says there is no connection; when it cannot be asked, nothing is claimed. */
    override fun online(): Boolean = try {
        @Suppress("DEPRECATION")
        (app.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager)?.activeNetworkInfo?.isConnected ?: true
    } catch (e: Exception) { true }

    private fun creator(item: MediaItem): Card? {
        val id = item.channelId?.takeIf { com.eumeter.eutube.phone.core.Links.isChannel(it) } ?: return null
        val name = item.title?.takeIf { it.isNotBlank() } ?: item.author?.takeIf { it.isNotBlank() } ?: return null
        return Card(videoId = id, title = name, thumbnail = item.cardImageUrl, channelId = id, author = name, isChannel = true, hasNew = item.hasNewContent())
    }

    /** Stage 1 plays videos. Channels and playlists have no video id and are left out until their screens exist. */
    private fun card(item: MediaItem?): Card? {
        val id = item?.videoId?.takeIf { it.isNotEmpty() } ?: return null
        if (item.type == MediaItem.TYPE_CHANNEL || item.type == MediaItem.TYPE_PLAYLIST) return null
        return Card(
            videoId = id,
            title = item.title.orEmpty(),
            subtitle = item.secondTitle?.toString().orEmpty(),
            thumbnail = item.cardImageUrl,
            badge = item.badgeText?.takeIf { it.isNotBlank() },
            live = item.isLive,
            // How far it was watched: YouTube's own figure, or this device's (SmartTube's state store, which the player writes), whichever is further.
            watchedPercent = maxOf(item.percentWatched, Resume.percent(watched.place(id))).coerceIn(0, 100),
            channelId = item.channelId?.takeIf { it.isNotEmpty() },
            author = item.author?.takeIf { it.isNotBlank() },
        )
    }

    companion object {
        private var booted = false

        /**
         * What SmartTube's own start (SplashPresenter.runOnceTasks) does before anything is asked of
         * the service, for a start that came through the phone interface instead.
         */
        fun boot(app: Context) {
            if (booted) return
            booted = true
            RxHelper.setupGlobalErrorHandler()
            GlobalPreferences.instance(app)
            if (GeneralData.instance(app).isProxyEnabled) ProxyManager(app).configureSystemProxy()
        }

        /** What went wrong, for a person. A network error's own text is a program's ("java.net.UnknownHostException: …"), so those are said in words. */
        fun say(error: Throwable?): String {
            var e: Throwable? = error
            repeat(8) {
                when (e) {
                    is java.net.UnknownHostException, is java.net.ConnectException, is java.net.NoRouteToHostException -> return "There is no connection to it just now."
                    is java.net.SocketTimeoutException -> return "It took too long to answer."
                    is javax.net.ssl.SSLException -> return "A safe connection could not be made."
                }
                e = e?.cause
            }
            return ownWords(error)
        }

        private fun ownWords(error: Throwable?): String = error?.message?.takeIf { it.isNotBlank() } ?: error?.javaClass?.simpleName ?: "?"

        /** RxHelper.execute with its Java callbacks named, so Kotlin picks the right one of its overloads. */
        fun <T> ask(source: Observable<T>, onResult: (T?) -> Unit, onError: (Throwable?) -> Unit, onDone: () -> Unit): Cancel =
            cancel(RxHelper.execute(source, OnResult<T> { onResult(it) }, OnError { onError(it) }, Runnable { onDone() }))

        fun cancel(action: Disposable?): Cancel = Cancel { if (action != null && !action.isDisposed) action.dispose() }
    }
}
