package com.eumeter.eutube.phone.core

/**
 * What can be done with a video beyond playing it, the phone interface's own few settings, and
 * what happens to a playing video when its screen is left. Rules only: the screens are
 * ui/Cards.kt (the menu of a card), ui/PhoneSettingsActivity and ui/PhonePlayerActivity.
 */

/** The addresses YouTube gives a video and a channel. Written out, never fetched from here. */
object Links {
    private val CHANNEL = Regex("^UC[A-Za-z0-9_-]{22}$")

    /** A channel's id as YouTube writes it; only such an id has a feed. */
    fun isChannel(id: String?): Boolean = id != null && CHANNEL.matches(id)
    fun watch(videoId: String): String = "https://www.youtube.com/watch?v=$videoId"
    fun channel(channelId: String): String = "https://www.youtube.com/channel/$channelId"
    /** The channel's public feed: its newest videos, with no account (eutube/docs/sources.md). */
    fun channelFeed(channelId: String): String = "https://www.youtube.com/feeds/videos.xml?channel_id=$channelId"

    /** What is shared or copied for a card: a source's entry by its page (or what plays), YouTube's by its watch address. */
    fun of(card: Card): String? = if (card.isChannel) card.channelId?.let(::channel) else if (card.fromSource) card.link ?: card.mediaUrl else card.videoId.takeIf { it.isNotEmpty() }?.let(::watch)
}

enum class CardAction { PLAY_NEXT, ADD_TO_QUEUE, PLAY_ON_TV, QUEUE_ON_TV, SHARE, COPY_LINK, OPEN_CHANNEL, OPEN_IN_BROWSER, HIDE, REMOVE_FROM_WATCHED }

/** The menu of a card: what is offered, in the order it is listed (by use, not by name). */
object CardActions {
    class Around(
        /** Something is playing or was played in this run: there is something to queue behind. */
        val queueExists: Boolean = false,
        val playingId: String? = null,
        /** A TV can take this card (core/Remote.kt). */
        val tvOffers: Boolean = false,
        /** A TV is linked and playing: the card can also go behind what it plays. */
        val tvPlaying: Boolean = false,
        /** This phone holds a place for it, or its card shows some of it watched. */
        val watched: Boolean = false,
    )

    fun of(card: Card, around: Around): List<CardAction> {
        if (card.isChannel) return listOf(CardAction.OPEN_CHANNEL, CardAction.SHARE, CardAction.COPY_LINK)
        val out = ArrayList<CardAction>()
        if (!card.fromSource && around.queueExists && card.videoId != around.playingId) { out += CardAction.PLAY_NEXT; out += CardAction.ADD_TO_QUEUE }
        if (around.tvOffers) { out += CardAction.PLAY_ON_TV; if (around.tvPlaying) out += CardAction.QUEUE_ON_TV }
        if (Links.of(card) != null) { out += CardAction.SHARE; out += CardAction.COPY_LINK }
        if (!card.fromSource && Links.isChannel(card.channelId)) out += CardAction.OPEN_CHANNEL
        if (card.link != null) out += CardAction.OPEN_IN_BROWSER
        out += CardAction.HIDE
        if (!card.fromSource && around.watched) out += CardAction.REMOVE_FROM_WATCHED
        return out
    }
}

/**
 * "Follow": a channel's public feed kept as one of the person's own sources. Nothing is asked of
 * anything when following: the feed is fetched when the source is opened, as every source is.
 */
object Follow {
    private val FEED = Regex("[?&]channel_id=([A-Za-z0-9_-]+)")

    /** The channel a source follows; null when it is any other source. */
    fun channel(source: Source): String? = if (source.kind != SourceKind.FEED) null else FEED.find(source.address)?.groupValues?.get(1)?.takeIf { Links.isChannel(it) }

    /** The channels followed in eutube, as the person named them, in their order. */
    fun channels(sources: List<Source>): List<Card> = newCards(emptyList(), sources.mapNotNull { s -> channel(s)?.let { Card(videoId = it, title = s.name, channelId = it, author = s.name, isChannel = true) } })

    /** The source that follows [channelId], whatever the person named it since. */
    fun find(sources: List<Source>, channelId: String): Source? =
        if (!Links.isChannel(channelId)) null else sources.firstOrNull { it.kind == SourceKind.FEED && Regex("[?&]channel_id=" + Regex.escape(channelId) + "(&|$)").containsMatchIn(it.address) }

    /** Adds the feed, named after the channel; the source it already is when followed before. Null when [channelId] is not a channel's. */
    fun add(sources: Sources, channelId: String, name: String?): Source? {
        if (!Links.isChannel(channelId)) return null
        find(sources.list, channelId)?.let { return it }
        return sources.add(name?.trim().orEmpty().ifEmpty { channelId }, Links.channelFeed(channelId), SourceKind.FEED).source
    }
}

/**
 * Videos the person hid on this phone ("Hide"): they are left out of every list of cards. Kept
 * with their titles so they can be shown again by name. Nothing is told to YouTube: its own "not
 * interested" needs an account.
 */
class Hidden(private val store: TextStore, private val most: Int = 2000) {
    data class Entry(val id: String, val title: String)

    /** Newest first. */
    var list: List<Entry> = Rows.decode(store.read(KEY)).mapNotNull { row -> row.getOrNull(0)?.takeIf { it.isNotEmpty() }?.let { Entry(it, row.getOrNull(1).orEmpty()) } }
        private set
    private var ids: Set<String> = list.mapTo(HashSet()) { it.id }

    fun isHidden(id: String): Boolean = id in ids
    fun visible(cards: List<Card>): List<Card> = if (ids.isEmpty()) cards else cards.filter { it.videoId !in ids }

    fun hide(card: Card) {
        if (card.videoId.isEmpty()) return
        save((listOf(Entry(card.videoId, card.title)) + list.filter { it.id != card.videoId }).take(most))
    }

    fun show(id: String) = save(list.filter { it.id != id })
    fun showAll() = save(emptyList())

    private fun save(next: List<Entry>) {
        list = next
        ids = next.mapTo(HashSet()) { it.id }
        store.write(KEY, Rows.encode(next.map { listOf(it.id, it.title) }))
    }

    companion object { const val KEY = "hidden" }
}

/**
 * The few settings that are the phone interface's own (everything about playback itself is
 * SmartTube's, shared with the TV face: data/Watched). Kept in the phone's own store.
 */
class PhoneSettings(private val store: TextStore) {
    /** Leaving the player while a video plays shrinks it to a small window, where the phone offers that. */
    var pictureInPicture: Boolean
        get() = flag(PIP, true)
        set(on) = store.write(PIP, if (on) "1" else "0")

    /** Sound goes on with the screen off or the app left. Off until the person turns it on. */
    var backgroundSound: Boolean
        get() = flag(BACKGROUND, false)
        set(on) = store.write(BACKGROUND, if (on) "1" else "0")

    /** While only the sound goes on, the next video starts by itself at the end (it asks the network with no screen up). Off until turned on. */
    var nextInBackground: Boolean
        get() = flag(NEXT_BEHIND, false)
        set(on) = store.write(NEXT_BEHIND, if (on) "1" else "0")

    private fun flag(key: String, otherwise: Boolean): Boolean = when (store.read(key)) { "1" -> true; "0" -> false; else -> otherwise }

    companion object {
        const val PIP = "set.pip"
        const val BACKGROUND = "set.background"
        const val NEXT_BEHIND = "set.background.next"
    }
}

/** What becomes of a playing video when its screen is left. */
object Away {
    /** The person went to the home screen or another app: the player becomes a small window. */
    fun shrinks(playing: Boolean, setting: Boolean, offered: Boolean): Boolean = playing && setting && offered

    /**
     * The screen is gone (turned off, covered, the small window not taken): the sound goes on.
     * Never after the person closed the small window: that is a stop.
     */
    fun keepsSound(playing: Boolean, setting: Boolean, windowClosed: Boolean): Boolean = playing && setting && !windowClosed

    /** A video ended: "when it ends" is followed on screen (the small window is on screen), and behind it only when the person said so. */
    fun followsEnd(onScreen: Boolean, soundBehind: Boolean, nextBehind: Boolean): Boolean = onScreen || (soundBehind && nextBehind)

    /** The small window's shape: the picture's own, inside what Android accepts (between 1:2.39 and 2.39:1). */
    fun shape(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 16 to 9
        return when {
            width * 100L > height * 239L -> 239 to 100
            height * 100L > width * 239L -> 100 to 239
            else -> width to height
        }
    }
}

/** Finding a setting by typing: every word typed is somewhere in what the row says, whatever the case. */
object SettingsSearch {
    fun matches(query: String, vararg texts: String?): Boolean {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val all = texts.filterNotNull().joinToString("\n").lowercase()
        return words.all { it in all }
    }
}
