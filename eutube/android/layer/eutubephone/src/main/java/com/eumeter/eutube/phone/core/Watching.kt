package com.eumeter.eutube.phone.core

/**
 * The rules of watching beyond the controls (core/PlayerModel): where a video opened again
 * starts, what plays when one ends, the speeds and tracks offered, captions' repeated lines.
 * Each follows what SmartTube's own controllers do behind its TV player (named at each rule), so
 * the two faces of the app behave alike over the one store they share; the stores and the engine
 * themselves are SmartTube's (data/Watched, data/PhonePlayback). Nothing here touches Android.
 */

/** A place in a video as SmartTube's state store keeps it. */
data class Kept(val positionMs: Long, val durationMs: Long, val speed: Float = 1f)

/** Resume, after SmartTube's VideoStateController (resetPositionIfNeeded, savePosition). */
object Resume {
    /** Their MUSIC_VIDEO_MAX_DURATION_MS: a shorter video starts again unless their setting says to remember it. */
    const val SHORT_MS = 6 * 60_000L
    /** Closer to the end than this, it was watched: it starts again. */
    const val ENDED_MS = 3_000L
    /** With no more than this left, what is kept is "watched to the end". */
    const val LEFT_MS = 1_000L
    /** While playing, the place is kept this often, so a phone that dies mid-video loses little. */
    const val KEEP_EVERY_MS = 30_000L

    /** Where a video opened again starts; null = from the beginning. */
    fun startAt(kept: Kept?, live: Boolean, rememberShort: Boolean): Long? {
        if (kept == null || live || kept.durationMs <= 0) return null
        if (kept.durationMs - kept.positionMs < ENDED_MS) return null
        if (kept.durationMs < SHORT_MS && !rememberShort) return null
        return kept.positionMs.takeIf { it > 0 }
    }

    /** What is kept of a video being left or paused; null = nothing worth keeping (not loaded, or live). */
    fun toKeep(positionMs: Long, durationMs: Long, live: Boolean, speed: Float): Kept? {
        if (live || durationMs <= 0 || positionMs < 0) return null
        val kept = if (speed > 0f) speed else 1f
        return if (durationMs - positionMs > LEFT_MS) Kept(positionMs.coerceAtMost(durationMs), durationMs, kept) else Kept(durationMs, durationMs, kept)
    }

    /** Watched to the end, as [startAt] reads it: it would start again. What is not finished is a place to go on from. */
    fun finished(kept: Kept): Boolean = kept.durationMs > 0 && kept.durationMs - kept.positionMs < ENDED_MS

    /** 0–100 for the bar on a card. */
    fun percent(kept: Kept?): Int = if (kept == null || kept.durationMs <= 0) 0 else (kept.positionMs * 100 / kept.durationMs).toInt().coerceIn(0, 100)

    /**
     * The speed a video starts at, after their restoreSpeedAndPositionIfNeeded: a live one at 1;
     * the video's own when their "remember speed for each video" is on and it was watched before;
     * otherwise [remembered], which is already what their settings say (1 unless they remember).
     */
    fun startSpeed(kept: Kept?, perVideo: Boolean, remembered: Float, live: Boolean): Float = when {
        live -> 1f
        perVideo && kept != null && kept.speed > 0f -> kept.speed
        remembered > 0f -> remembered
        else -> 1f
    }
}

/** Says when the place is due to be kept again while a video plays. */
class KeepClock(private val now: () -> Long) {
    private var last = now()
    fun kept() { last = now() }
    fun due(playing: Boolean): Boolean = playing && now() - last >= Resume.KEEP_EVERY_MS
}

/** SmartTube's PLAYBACK_MODE_* in their order: what happens when a video ends. [code] is their number. */
enum class EndMode(val code: Int) {
    PAUSE(0), CLOSE(1), ALL(2), ONE(3), SHUFFLE(4), LIST(5), REVERSE_LIST(6);

    companion object {
        /** What the phone offers; another mode set from the TV's settings is kept and shown as it is. */
        val OFFERED = listOf(ALL, ONE, PAUSE, CLOSE)
        fun of(code: Int): EndMode = values().firstOrNull { it.code == code } ?: ALL
    }
}

sealed class AtEnd {
    object Stay : AtEnd()
    object Close : AtEnd()
    object Replay : AtEnd()
    data class Play(val card: Card, val fromQueue: Boolean) : AtEnd()
}

sealed class GoBack {
    object Nothing : GoBack()
    object Restart : GoBack()
    data class Play(val card: Card) : GoBack()
}

/** Next and previous, after SmartTube's VideoLoaderController (applyPlaybackMode) and SuggestionsController.getNext. */
object UpNext {
    /** Their BEGIN_THRESHOLD_MS: past this, "previous" goes to the start of the same video. */
    const val RESTART_MS = 10_000L

    /** What "next" plays: what is queued first, then what YouTube says comes next. */
    fun next(queued: Card?, suggested: Card?): AtEnd =
        queued?.let { AtEnd.Play(it, fromQueue = true) } ?: suggested?.let { AtEnd.Play(it, fromQueue = false) } ?: AtEnd.Stay

    /**
     * A video ended. [queueKeepsMode] is their "queue respects playback mode": off (their default),
     * a queued video plays even when the mode says stop or close.
     */
    fun atEnd(mode: EndMode, queued: Card?, suggested: Card?, queueKeepsMode: Boolean = false): AtEnd = when (mode) {
        EndMode.ONE -> AtEnd.Replay
        // Shuffle and the playlist orders need playlists, which the phone does not have yet: without one their code plays on.
        EndMode.ALL, EndMode.SHUFFLE, EndMode.REVERSE_LIST -> next(queued, suggested)
        EndMode.LIST -> next(queued, null)
        EndMode.PAUSE -> if (queued != null && !queueKeepsMode) next(queued, null) else AtEnd.Stay
        EndMode.CLOSE -> if (queued != null && !queueKeepsMode) next(queued, null) else AtEnd.Close
    }

    fun previous(positionMs: Long, before: Card?): GoBack = when {
        positionMs > RESTART_MS -> GoBack.Restart
        before != null -> GoBack.Play(before)
        positionMs > 0 -> GoBack.Restart
        else -> GoBack.Nothing
    }
}

/** One line of a chooser. [key] is the caller's handle (an index into what it listed). */
data class Choice(val key: Int, val label: String, val chosen: Boolean)

/** A track as the engine lists it: a quality, a sound track, a captions language. */
data class Track(val label: String?, val isDefault: Boolean, val selected: Boolean)

object Choices {
    /** 1× · 1.25× · 0.5× */
    fun speedLabel(speed: Float): String {
        val hundredths = Math.round(speed * 100)
        val whole = hundredths / 100; val part = hundredths % 100
        val digits = when { part == 0 -> "$whole"; part % 10 == 0 -> "$whole.${part / 10}"; else -> "$whole." + (if (part < 10) "0$part" else "$part") }
        return "$digits×"
    }

    fun sameSpeed(a: Float, b: Float): Boolean = Math.abs(a - b) < 0.005f

    /** SmartTube's list of speeds (short or long, by their setting), with the one in use among them even if their list lacks it. */
    fun speeds(steps: List<Float>, current: Float): List<Choice> {
        val all = (if (current > 0f && steps.none { sameSpeed(it, current) }) steps + current else steps).filter { it > 0f }.sorted()
        return all.map { Choice(Math.round(it * 100), speedLabel(it), sameSpeed(it, current)) }
    }

    /**
     * The engine's tracks as a chooser: their own titles, "off" (their default entry) under our
     * word for it, an entry with no title left out, the same title once (the selected one of
     * them when there is one). Keys are places in [tracks].
     */
    fun tracks(tracks: List<Track>, offLabel: String): List<Choice> {
        val out = ArrayList<Choice>()
        val at = HashMap<String, Int>()
        tracks.forEachIndexed { index, track ->
            val label = (if (track.isDefault) offLabel else track.label?.trim()).orEmpty()
            if (label.isEmpty()) return@forEachIndexed
            val had = at[label]
            if (had == null) { at[label] = out.size; out += Choice(index, label, track.selected) }
            else if (track.selected && !out[had].chosen) out[had] = Choice(index, label, true)
        }
        // Nothing marked: "off" is what is in effect when the engine lists it.
        if (out.none { it.chosen }) { val off = out.indexOfFirst { it.label == offLabel }; if (off >= 0) out[off] = out[off].copy(chosen = true) }
        return out
    }

    fun chosenLabel(choices: List<Choice>): String? = choices.firstOrNull { it.chosen }?.label
}

/**
 * Captions that come a line at a time repeat the line before (YouTube's automatic ones). This is
 * SmartTube's own mending of that (SubtitleManager.forceCenterAlignment), kept as text so it can
 * be tested: each cue is shown without what the last one already said.
 */
class CaptionLines {
    private var said: String? = null

    fun reset() { said = null }

    fun clean(cues: List<String>): List<String> {
        val out = ArrayList<String>()
        for (text in cues) {
            val before = said
            if (text.endsWith("\n") || text.endsWith(" ")) {           // their "vtt" case: kept back, shown with the next
                said = text
            } else if (text.contains("\n")) {                           // their "ttml" case: two lines, the first already said
                out += if (before != null && before.isNotEmpty() && text.contains(before)) text.replace(before, "").replace("\n", "") else text
                val lines = text.split("\n")
                said = if (lines.size == 2) lines[1] else text
            } else {
                val shown = if (before != null && before.isNotEmpty()) text.replace(before, "") else text
                out += shown
                said = shown
            }
        }
        return out
    }
}

/**
 * What was played in this run of the app, in order, with a place in it: what "previous" goes back
 * to and "next" comes forward to again. SmartTube keeps the same thing in its Playlist; on the
 * phone nothing else fills that, and its entries are matched by more than the video (a channel
 * learnt later changes the match), so the phone keeps its own, by video alone. Opening something
 * new from anywhere drops what was ahead, as theirs does.
 */
class Trail(private val most: Int = 100) {
    private val cards = ArrayList<Card>()
    private var at = -1
    /** Videos ahead that the person put there ("Play next", "Add to queue"): they stay when something else is opened. */
    private val asked = HashSet<String>()

    /** What the person queued, in the order it will play. */
    val queue: List<Card> get() = cards.drop(at + 1).filter { it.videoId in asked }

    /** [card] plays right after what is playing. Nothing happens when it is what is playing. */
    fun playNext(card: Card) = put(card, last = false)

    /** [card] plays after everything the person queued before it. */
    fun addToQueue(card: Card) = put(card, last = true)

    private fun put(card: Card, last: Boolean) {
        if (card.videoId == current?.videoId) return
        val had = cards.indexOfFirst { it.videoId == card.videoId }
        if (had >= 0) { cards.removeAt(had); if (had < at) at-- }
        var to = at + 1
        if (last) while (to < cards.size && cards[to].videoId in asked) to++
        cards.add(to, card)
        asked += card.videoId
    }

    /** The queue emptied; what was played stays. */
    fun clearQueue() {
        cards.removeAll { it.videoId in asked }
        asked.clear()
    }

    val current: Card? get() = cards.getOrNull(at)
    fun next(): Card? = cards.getOrNull(at + 1)
    fun previous(): Card? = if (at > 0) cards[at - 1] else null

    /** [card] is now playing. [fromTrail]: it was reached by next or previous along the trail. */
    fun opened(card: Card, fromTrail: Boolean = false) {
        val have = cards.indexOfFirst { it.videoId == card.videoId }
        if (have >= 0 && (fromTrail || have == at)) { at = have; cards[have] = card; asked -= card.videoId; return }
        // Something new: what lay ahead from going back is dropped; what the person queued stays, after it.
        var i = cards.size - 1
        while (i > at) { if (cards[i].videoId !in asked || cards[i].videoId == card.videoId) cards.removeAt(i); i-- }
        asked -= card.videoId
        val earlier = cards.indexOfFirst { it.videoId == card.videoId }
        if (earlier >= 0) { cards.removeAt(earlier); at-- }
        at++
        cards.add(at, card)
        while (cards.size > most && at > 0) { cards.removeAt(0); at-- }
    }
}
