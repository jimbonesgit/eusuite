package com.eumeter.eutube.phone.core

/**
 * What the phone interface asks of the data layer, and nothing more. The real one
 * (data/SmartTubeData) answers from SmartTube's services; the tests answer from a fake.
 * Nothing in core/ touches Android, Rx or SmartTube, so every rule here runs on a plain JVM.
 *
 * Every call answers on the caller's thread (the real one: the main thread) and may answer
 * several times: SmartTube's home arrives a few shelves at a time.
 */
interface PhoneData {
    fun shelves(section: Section, onBatch: (List<Shelf>) -> Unit, onError: (String) -> Unit, onDone: () -> Unit): Cancel
    fun search(query: String, onBatch: (List<Shelf>) -> Unit, onError: (String) -> Unit, onDone: () -> Unit): Cancel
    fun suggestions(text: String, onResult: (List<String>) -> Unit): Cancel
    /** The next part of a shelf that says it has more; null when there was none after all. */
    fun more(shelf: Shelf, onResult: (Shelf?) -> Unit, onError: (String) -> Unit): Cancel
    /** A channel's own page: its shelves, as a section's. */
    fun channel(channelId: String, onBatch: (List<Shelf>) -> Unit, onError: (String) -> Unit, onDone: () -> Unit): Cancel
    /** Whether an account is signed in. Asked when a place came back empty, to say why (core/Blank.kt). */
    fun signedIn(): Boolean = false
    /** Whether any channel is followed in eutube itself (core/Actions.kt, Follow), which needs no account. */
    fun follows(): Boolean = false
    /** False only when the phone is known to have no connection. */
    fun online(): Boolean = true
}

fun interface Cancel {
    fun cancel()

    companion object {
        val NONE = Cancel { }
    }
}

/**
 * YouTube's sections, in the suggested order. HOME is its recommendations; FOLLOWING the newest
 * videos of the channels the person follows and CREATORS those channels themselves, whether they
 * are followed with the account or in eutube; HISTORY what the account watched.
 */
enum class Section { HOME, FOLLOWING, CREATORS, HISTORY, TRENDING, MUSIC, NEWS, GAMING, LIVE, SPORTS }

/** One thing that can be played. */
data class Card(
    val videoId: String,
    val title: String,
    val subtitle: String = "",
    val thumbnail: String? = null,
    /** What SmartTube shows in the corner of the picture: a length, or LIVE. */
    val badge: String? = null,
    val live: Boolean = false,
    /** 0–100, how much of it was watched; 0 when unknown. */
    val watchedPercent: Int = 0,
    /**
     * Set for a thing from one of the person's own sources (core/Sources.kt), where [videoId] is
     * only an identity and not YouTube's: the address that plays as it is, or null when the source
     * gave none and only its page can be opened.
     */
    val mediaUrl: String? = null,
    /** Its page on the web, when the source gave one. */
    val link: String? = null,
    val description: String = "",
    val fromSource: Boolean = false,
    /** YouTube's id of the channel it is on, when the data layer said; null for a source's entry and when not known yet. */
    val channelId: String? = null,
    /** The channel's name alone, when known ([subtitle] is the whole line of detail). */
    val author: String? = null,
    /** A channel and not a video: [title] is its name, [channelId] its id ([videoId] repeats it, as an identity only). */
    val isChannel: Boolean = false,
    /** A channel that has something new since the person last looked. */
    val hasNew: Boolean = false,
)

/** A titled run of cards: one row of home, one group of a search. */
data class Shelf(
    val title: String?,
    val cards: List<Card>,
    val hasMore: Boolean = false,
    /** The data layer's own handle for asking for more; opaque here. */
    val handle: Any? = null,
    /** How many things the data layer sent in this run that are not videos and so are not among [cards]. */
    val leftOut: Int = 0,
)

/** Cards of [more] that [have] does not hold yet, in order. A video is one card however often it is sent. */
fun newCards(have: List<Card>, more: List<Card>): List<Card> {
    val seen = have.mapTo(HashSet()) { it.videoId }
    return more.filter { seen.add(it.videoId) }
}
