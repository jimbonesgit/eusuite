package com.eumeter.eustudio

/**
 * THE GRID OF TRACKS AND BLOCKS (Jim, 2026-12-17: "see the grid overall of the tracks and segments to move around
 * and work with and copy repeat etc. normal stuff"): the rules a block follows when it is repeated or put on another
 * track, as plain functions of a project.
 */
object Arrange {
    /** What kind of sound a track makes: notes on an instrument, drums, or recordings as they are. */
    enum class Kind { NOTES, DRUMS, RECORDINGS }

    fun kindOf(p: Project, track: String): Kind {
        val t = p.track(track) ?: return Kind.RECORDINGS
        return when (p.instruments[t.instrument]) {
            null -> Kind.RECORDINGS
            is DrumInstrument -> Kind.DRUMS
            else -> Kind.NOTES
        }
    }

    /**
     * Why [pl] may not go onto [track], in words, or null when it may: a drum block played on a melody's sound (or the
     * other way round) would play the wrong thing, and a track of recordings plays no blocks.
     */
    fun whyNot(p: Project, pl: Placement, track: String): String? {
        val to = kindOf(p, track)
        val name = p.track(track)?.name ?: "that track"
        return when {
            to == Kind.RECORDINGS -> "$name plays recordings, not blocks"
            to != kindOf(p, pl.track) -> if (to == Kind.DRUMS) "$name is drums: a block of notes can't go there" else "$name plays notes: a drum block can't go there"
            else -> null
        }
    }

    /** [pl] once more straight after itself; what follows it on its track moves along by its length, so nothing overlaps. */
    fun repeat(p: Project, pl: Placement): Project? {
        val k = p.arrangement.indexOf(pl)
        if (k < 0) return null
        val len = p.lengthOf(pl)
        if (len <= 0) return null
        val end = pl.at + len
        val moved = p.arrangement.mapIndexed { i, o -> if (i != k && o.track == pl.track && o.at >= end - 1e-9) o.copy(at = o.at + len) else o }
        val clips = p.clips.map { c -> if (c.track == pl.track && c.at >= end - 1e-9) c.copy(at = c.at + len) else c }
        return p.copy(arrangement = moved + Placement(pl.track, pl.pattern, end, pl.length), clips = clips)
    }
}
