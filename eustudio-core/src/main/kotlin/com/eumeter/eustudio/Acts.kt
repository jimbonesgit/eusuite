package com.eumeter.eustudio

/** One thing done to a project by hand: the project [from] before it and [to] after it. */
class Act(val from: Project, val to: Project)

/**
 * UNDO AND REDO ARE OF WHAT THE PERSON DID. Each act made in eustudio is kept
 * as what the project was before and after it; a new act ends what could be
 * redone; the last [limit] are kept.
 *
 * A project is plain files that a helper may change while it is open. WHAT
 * CAME FROM OUTSIDE IS NOT AN ACT OF THE PERSON'S, so Undo never takes it
 * away: it steps over it, to the last thing done by hand, and takes back only
 * that ([Acts.apply]). What came from outside has a way back of its own,
 * asked for by name (Studio.putBackOutside).
 */
class ActHistory(private val limit: Int = 200) {
    private val back = ArrayDeque<Act>()
    private val forward = ArrayDeque<Act>()

    val canUndo: Boolean get() = back.isNotEmpty()
    val canRedo: Boolean get() = forward.isNotEmpty()

    fun did(act: Act) {
        back.addLast(act)
        while (back.size > limit) back.removeFirst()
        forward.clear()
    }

    /** The last act, to be taken back; null when there is none. */
    fun undo(): Act? = back.removeLastOrNull()?.also { forward.addLast(it) }

    /** The act last undone, to be done again; null when there is none. */
    fun redo(): Act? = forward.removeLastOrNull()?.also { back.addLast(it) }

    fun clear() { back.clear(); forward.clear() }
}

/**
 * ONE ACT DONE, OR TAKEN BACK, ON A PROJECT THAT HAS MOVED ON. Going from
 * [from] to [to] changed certain values: those are changed in [now] and
 * nothing else is touched. Where [now] no longer holds what [from] held (a
 * file was rewritten from outside since), what is there now STAYS, and is
 * named in [Result.kept], so it can be said.
 *
 * As fine as the pieces are: a value of project.json, a track's level, one
 * block on the timeline, one note of a pattern. So a note written by hand is
 * taken back out of a pattern a helper has since added other notes to.
 */
object Acts {
    class Result(val project: Project, /** What was left as it is because it was changed from outside since. */ val kept: List<String>)

    private class Going {
        val kept = LinkedHashSet<String>()

        fun <T> one(name: String, f: T, t: T, n: T): T = when {
            f == t || n == t -> n
            n == f -> t
            else -> { kept += name; n }
        }

        /** Things with no name of their own (notes, blocks): those that went are taken out, those that came are put in. */
        fun <T> some(name: String, f: List<T>, t: List<T>, n: List<T>): List<T> {
            if (f == t || n == t) return n
            if (n == f) return t
            val gone = ArrayList(f).also { l -> t.forEach { l.remove(it) } }
            val come = ArrayList(t).also { l -> f.forEach { l.remove(it) } }
            val out = ArrayList(n)
            // what this act would take away is not there as it was: it was changed from outside, and stays
            if (!gone.all { out.remove(it) }) { kept += name; return n }
            return out + come
        }

        fun pattern(f: Pattern, t: Pattern, n: Pattern): Pattern {
            val name = "block ${n.name}"
            return n.copy(
                name = one(name, f.name, t.name, n.name), length = one(name, f.length, t.length, n.length),
                notes = some(name, f.notes, t.notes, n.notes), heard = one(name, f.heard, t.heard, n.heard), extra = one(name, f.extra, t.extra, n.extra),
            )
        }

        fun track(f: Track, t: Track, n: Track): Track {
            val name = "track ${n.name}"
            return Track(
                n.id, one(name, f.name, t.name, n.name), one(name, f.instrument, t.instrument, n.instrument), one(name, f.gain, t.gain, n.gain),
                one(name, f.pan, t.pan, n.pan), one(name, f.mute, t.mute, n.mute), one(name, f.solo, t.solo, n.solo), one(name, f.extra, t.extra, n.extra),
                one(name, f.effects, t.effects, n.effects),
            )
        }

        fun <T : Any> pieces(kind: String, f: Map<String, T>, t: Map<String, T>, n: Map<String, T>, named: (T) -> String, both: ((T, T, T) -> T)?): Map<String, T> {
            if (f == t) return n
            val out = LinkedHashMap(n)
            for (id in f.keys + t.keys) {
                val a = f[id]; val b = t[id]; val c = n[id]
                if (a == b || c == b) continue
                when {
                    c == a -> if (b == null) out.remove(id) else out[id] = b
                    both != null && a != null && b != null && c != null -> out[id] = both(a, b, c)
                    else -> kept += "$kind ${(c ?: a ?: b)?.let(named) ?: id}"
                }
            }
            return out
        }

        fun tracks(f: List<Track>, t: List<Track>, n: List<Track>): List<Track> {
            if (f == t) return n
            if (n == f) return t
            val fs = f.associateBy { it.id }; val ts = t.associateBy { it.id }
            val out = pieces("track", fs, ts, n.associateBy { it.id }, { it.name }, ::track)
            // the order: the act's own when nothing from outside moved the rows, otherwise as they stand, new ones where they were
            if (n.map { it.id } == f.map { it.id }) return (t.map { it.id } + out.keys).distinct().mapNotNull { out[it] }
            val order = n.map { it.id }.filterTo(ArrayList()) { it in out }
            for ((k, tr) in t.withIndex()) if (tr.id in out && tr.id !in order) order.add(minOf(k, order.size), tr.id)
            return order.mapNotNull { out[it] }
        }
    }

    fun apply(from: Project, to: Project, now: Project): Result {
        if (now == from) return Result(to, emptyList())
        val g = Going()
        var p = now.copy(
            name = g.one("the name", from.name, to.name, now.name), tempo = g.one("the tempo", from.tempo, to.tempo, now.tempo),
            beatsPerBar = g.one("the time signature", from.beatsPerBar, to.beatsPerBar, now.beatsPerBar), beatUnit = g.one("the time signature", from.beatUnit, to.beatUnit, now.beatUnit),
            key = g.one("the key", from.key, to.key, now.key), masterGain = g.one("the whole mix's level", from.masterGain, to.masterGain, now.masterGain),
            loop = g.one("the part that goes round", from.loop, to.loop, now.loop), extra = g.one("project.json", from.extra, to.extra, now.extra),
            tracks = g.tracks(from.tracks, to.tracks, now.tracks),
            arrangement = g.some("blocks on the timeline", from.arrangement, to.arrangement, now.arrangement),
            clips = g.some("recordings on the timeline", from.clips, to.clips, now.clips),
            instruments = g.pieces("sound", from.instruments, to.instruments, now.instruments, { it.name }, null),
            patterns = g.pieces("block", from.patterns, to.patterns, now.patterns, { it.name }, g::pattern),
            masterEffects = g.one("the whole mix's effects", from.masterEffects, to.masterEffects, now.masterEffects),
        )
        // nothing that something from outside now leans on is taken from under it: a track that blocks were put on, a block that was placed, a sound a track plays
        for (t in now.tracks) if (p.track(t.id) == null && (p.arrangement.any { it.track == t.id } || p.clips.any { it.track == t.id })) { p = p.copy(tracks = p.tracks + t); g.kept += "track ${t.name}" }
        for ((id, b) in now.patterns) if (id !in p.patterns && p.arrangement.any { it.pattern == id }) { p = p.copy(patterns = p.patterns + (id to b)); g.kept += "block ${b.name}" }
        for ((id, i) in now.instruments) if (id !in p.instruments && p.tracks.any { it.instrument == id }) { p = p.copy(instruments = p.instruments + (id to i)); g.kept += "sound ${i.name}" }
        return Result(p, g.kept.toList())
    }
}
