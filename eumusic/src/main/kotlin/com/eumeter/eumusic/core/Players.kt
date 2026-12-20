package com.eumeter.eumusic.core

/**
 * ONE PLAYER, as the app that owns it reports it to the system: what is on, where it stands, what it obeys.
 * Nothing here comes from a service's own interface (docs/EUMUSIC.md), so Spotify, YouTube, a podcast app and
 * eubrowser are the same kind of thing.
 */
data class Player(
    /** The app's package: one tile per app. */
    val id: String,
    val app: String,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val state: State = State.AWAY,
    /** Where it stood at [at] (the phone's time since it started), moving at [speed] while it plays. */
    val position: Long = 0,
    val at: Long = 0,
    val speed: Float = 1f,
    /** 0 = not said (a live stream, or an app that keeps it to itself). */
    val duration: Long = 0,
    val can: Set<Can> = emptySet(),
    /** What comes next, where the app says so (most do not). */
    val queue: List<Queued> = emptyList(),
    val queueAt: Long = -1,
    /** The app's own further buttons, as it gives them to the system (Spotify: shuffle, repeat, like), in its order and its words. */
    val own: List<Own> = emptyList(),
) {
    data class Own(val action: String, val name: String, val icon: Int) {
        val shuffles: Boolean get() = (action + " " + name).contains("shuffle", ignoreCase = true)
    }

    /** AWAY: the app has nothing open to control just now; its tile stays and wakes it. */
    enum class State { PLAYING, WAITING, PAUSED, AWAY }
    enum class Can { PLAY, PAUSE, NEXT, PREVIOUS, SEEK, QUEUE, LINK }
    data class Queued(val id: Long, val title: String, val subtitle: String)

    /** Sounding, or about to (buffering counts: it was started). */
    val on: Boolean get() = state == State.PLAYING || state == State.WAITING

    /** Where it stands at [now], worked out, so nothing has to ask the app every second. */
    fun positionAt(now: Long): Long {
        val p = if (state == State.PLAYING && at > 0) position + ((now - at) * speed).toLong() else position
        return if (duration > 0) p.coerceIn(0, duration) else p.coerceAtLeast(0)
    }

    /** One line of what is on: "Title · Artist", or what there is. */
    val line: String get() = listOf(title, artist).filter { it.isNotBlank() }.distinct().joinToString(" · ")
}

/** THE GATE: one sounds at a time, unless the person lets several. */
object Gate {
    /** Which players to pause when the person starts [id] here. Their places are their own apps' to keep. */
    fun toPause(players: List<Player>, id: String, oneAtATime: Boolean): List<String> =
        if (!oneAtATime) emptyList() else players.filter { it.id != id && it.on }.map { it.id }
}

/** THE SHELF: the players that have a tile, in the order they came. Those that go away keep it. */
object Shelf {
    fun decode(s: String?): List<Pair<String, String>> = s.orEmpty().lines().mapNotNull { l ->
        val i = l.indexOf('\t'); if (i <= 0) null else l.substring(0, i) to l.substring(i + 1)
    }.distinctBy { it.first }

    fun encode(l: List<Pair<String, String>>): String =
        l.joinToString("\n") { (id, name) -> id + "\t" + name.replace('\t', ' ').replace('\n', ' ') }

    /**
     * The tiles to show: every kept app, with what it reports now or away; then any app heard for the first time.
     * An app taken off ([off]) stays off until it plays again.
     */
    fun show(kept: List<Pair<String, String>>, heard: List<Player>, off: Set<String>): List<Player> {
        val now = heard.associateBy { it.id }
        val old = kept.map { (id, name) -> now[id] ?: Player(id, name) }
        val new = heard.filter { p -> kept.none { it.first == p.id } }
        return (old + new).filter { it.id !in off || it.on }
    }
}

/** A length as a player shows it: 3:05, 1:02:09. */
fun clockOf(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
