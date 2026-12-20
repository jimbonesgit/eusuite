package com.eumeter.eustudio

/**
 * STARTING FROM A FEEL (Jim, 2026-12-17: "we want no music experience needed able to compose the auditory vision,
 * quincy jonesing it"). A person who cannot name a chord picks how the piece should feel, and gets a small band to
 * work with: a beat, a bass line and chords that fit together, in a key, at a tempo, and an empty tune for their own
 * idea. Nothing is generated: each feel is a fixed, plain recipe (the chords every songbook teaches for it, the beat a
 * drummer would play), and everything it makes is ordinary notes and sounds in the editor, to change or throw away.
 */
object Grooves {
    /** How a feel's chords are played: held for the bar, or struck in a rhythm. */
    enum class Chords { HELD, STABS }

    /** How its bass plays the chord's root: once a bar, on 1 and 3, on every eighth, or late and nodding. */
    enum class Bass { LONG, HALVES, EIGHTHS, NODDING }

    data class Feel(
        val id: String,
        /** What the person reads on the button. */
        val name: String,
        /** One plain sentence: how it sounds, then the musical facts for whoever wants them. */
        val about: String,
        val tempo: Double,
        /** The key's root as a pitch class (0 = C) and whether it is minor. */
        val root: Int,
        val minor: Boolean,
        /** One chord a bar, four bars, each as semitones above the key's root (its triad is major or minor by [minorChords]). */
        val progression: List<Int>,
        val minorChords: List<Boolean>,
        val chords: Chords,
        val bass: Bass,
        /** One bar of drums: (beat, kit piece, how hard). */
        val beat: List<Triple<Double, Int, Double>>,
    ) {
        val key: String get() = NAMES[Math.floorMod(root, 12)] + if (minor) " minor" else " major"
    }

    private val NAMES = listOf("C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")
    // the kit's pieces (Starter.kit)
    private const val KICK = 36; private const val SNARE = 38; private const val CLAP = 39; private const val HAT = 42; private const val OPEN = 46

    private fun hits(piece: Int, vel: Double, vararg at: Double) = at.map { Triple(it, piece, vel) }
    private fun every(step: Double, piece: Int, vel: Double, from: Double = 0.0) = generateSequence(from) { it + step }.takeWhile { it < 4.0 - 1e-9 }.map { Triple(it, piece, vel) }.toList()

    val FEELS: List<Feel> = listOf(
        Feel("bright", "Bright and steady", "Happy and easy to sing over, like a pop song. C major, 110 beats a minute.",
            110.0, 0, false, listOf(0, 7, 9, 5), listOf(false, false, true, false), Chords.STABS, Bass.HALVES,
            hits(KICK, 0.9, 0.0, 2.0, 2.5) + hits(SNARE, 0.8, 1.0, 3.0) + every(0.5, HAT, 0.45)),
        Feel("warm", "Slow and warm", "Gentle and tender, like a ballad. F major, 72 beats a minute.",
            72.0, 5, false, listOf(0, 9, 5, 7), listOf(false, true, false, false), Chords.HELD, Bass.LONG,
            hits(KICK, 0.7, 0.0, 2.5) + hits(SNARE, 0.45, 1.0, 3.0) + every(1.0, HAT, 0.3)),
        Feel("laidback", "Laid back", "A head-nodding beat that takes its time, like hip-hop. A minor, 86 beats a minute.",
            86.0, 9, true, listOf(0, 8, 3, 10), listOf(true, false, false, false), Chords.HELD, Bass.NODDING,
            hits(KICK, 0.95, 0.0, 1.75, 2.5) + hits(SNARE, 0.85, 1.0, 3.0) + every(0.5, HAT, 0.4) + hits(OPEN, 0.35, 3.5)),
        Feel("driving", "Driving", "Keeps pushing forward, made for dancing. A minor, 124 beats a minute.",
            124.0, 9, true, listOf(0, 8, 3, 10), listOf(true, false, false, false), Chords.STABS, Bass.EIGHTHS,
            every(1.0, KICK, 0.95) + hits(CLAP, 0.75, 1.0, 3.0) + every(1.0, OPEN, 0.4, 0.5) + every(0.25, HAT, 0.25)),
        Feel("dark", "Dark and slow", "Heavy and brooding, half as fast as it could go, like a film's tense scene. D minor, 66 beats a minute.",
            66.0, 2, true, listOf(0, 5, 0, 7), listOf(true, true, true, false), Chords.HELD, Bass.LONG,
            hits(KICK, 0.9, 0.0, 2.75) + hits(SNARE, 0.8, 2.0) + every(1.0, HAT, 0.3)),
    )

    fun feel(id: String): Feel? = FEELS.firstOrNull { it.id == id }

    /** A soft, round sound low down: mostly the tone itself, a little of its octave. */
    fun bassWave(points: Int = 64): List<Double> = List(points) { i ->
        val x = 2.0 * Math.PI * i / points
        Math.round((0.85 * Math.sin(x) + 0.15 * Math.sin(2 * x)) * 1000.0) / 1000.0
    }

    /** A gentle, wide sound for chords: odd overtones fading fast, like a soft organ. */
    fun padWave(points: Int = 64): List<Double> = List(points) { i ->
        val x = 2.0 * Math.PI * i / points
        Math.round((0.6 * Math.sin(x) + 0.25 * Math.sin(3 * x) + 0.1 * Math.sin(5 * x)) * 1000.0) / 1000.0
    }

    /** The chord of bar [bar]: its three notes near middle C, voiced so that each chord moves as little as it can from C4–G4. */
    fun triad(f: Feel, bar: Int): List<Int> {
        val rootPc = Math.floorMod(f.root + f.progression[bar % 4], 12)
        val third = if (f.minorChords[bar % 4]) 3 else 4
        // the root in the octave from F3 up, so that the chord sits round middle C
        val root = 53 + Math.floorMod(rootPc - 5, 12)
        return listOf(root, root + third, root + 7)
    }

    /** The bass's note for bar [bar]: the chord's root in the octave from E1 up. */
    fun bassNote(f: Feel, bar: Int): Int = 28 + Math.floorMod(f.root + f.progression[bar % 4] - 4, 12)

    /** A new piece in [f]'s feel, named [name]: drums, bass, chords and an empty tune, four bars, played twice. */
    fun project(f: Feel, name: String): Project {
        val bars = 4
        val bar = 4.0
        val kit = Starter.kit()
        val bass = WaveInstrument("bass", "Round bass", bassWave(), Envelope(attack = 0.005, decay = 0.25, sustain = 0.6, release = 0.08), gain = 0.55)
        val pad = WaveInstrument("pad", "Soft chords", padWave(), Envelope(attack = if (f.chords == Chords.HELD) 0.12 else 0.01, decay = 0.3, sustain = 0.6, release = 0.4), gain = 0.28)
        val lead = WaveInstrument("lead", "Your sound", Starter.softWave(), gain = 0.5)

        val beat = Pattern("beat", "Beat", bar, f.beat.map { (at, piece, vel) -> Note(at, 0.25, piece, vel) }.sortedWith(compareBy({ it.start }, { it.pitch })))
        val chordNotes = (0 until bars).flatMap { b ->
            val at = b * bar
            val notes = triad(f, b)
            when (f.chords) {
                Chords.HELD -> notes.map { Note(at, bar, it, 0.55) }
                // struck on 1, the "and" of 2, and 4: the push most pop and dance chords have
                Chords.STABS -> listOf(0.0 to 1.0, 1.5 to 1.0, 3.0 to 1.0).flatMap { (o, len) -> notes.map { Note(at + o, len * 0.9, it, 0.6) } }
            }
        }
        val bassNotes = (0 until bars).flatMap { b ->
            val at = b * bar
            val n = bassNote(f, b)
            when (f.bass) {
                Bass.LONG -> listOf(Note(at, bar * 0.95, n, 0.8))
                Bass.HALVES -> listOf(Note(at, 1.75, n, 0.85), Note(at + 2.0, 1.75, n, 0.75))
                Bass.EIGHTHS -> (0 until 8).map { k -> Note(at + k * 0.5, 0.4, n, if (k % 2 == 0) 0.85 else 0.65) }
                Bass.NODDING -> listOf(Note(at, 1.5, n, 0.85), Note(at + 1.75, 0.5, n, 0.6), Note(at + 2.5, 1.25, n + 12, 0.7))
            }
        }
        val chords = Pattern("chords", "Chords", bars * bar, chordNotes)
        val bassline = Pattern("bassline", "Bass line", bars * bar, bassNotes)
        val tune = Pattern("tune", "Your tune", bars * bar)
        val twice = 2 * bars * bar
        return Project(
            name = name, tempo = f.tempo, key = f.key,
            tracks = listOf(Track("drums", "Drums", kit.id), Track("bass", "Bass", bass.id), Track("chords", "Chords", pad.id), Track("tune", "Your tune", lead.id)),
            arrangement = listOf(
                Placement("drums", beat.id, 0.0, twice),
                Placement("bass", bassline.id, 0.0, twice),
                Placement("chords", chords.id, 0.0, twice),
                Placement("tune", tune.id, 0.0),
            ),
            instruments = linkedMapOf(kit.id to kit, bass.id to bass, pad.id to pad, lead.id to lead),
            patterns = linkedMapOf(beat.id to beat, bassline.id to bassline, chords.id to chords, tune.id to tune),
        )
    }

    // ── one part at a time: a ready-made beat, bass line or chords for a piece already begun ──

    enum class Part(val track: String) { BEAT("drums"), BASS("bass"), CHORDS("chords"), TUNE("tune") }

    /** [f] in the piece's own key, when that is one that is understood. */
    private fun inKey(p: Project, f: Feel): Feel = Scale.of(p.key)?.let { f.copy(root = it.root) } ?: f

    /** A minor key has the third that makes it one; a ready-made bass or chords of the other kind would clash with it. */
    private fun fits(p: Project, f: Feel): Boolean = Scale.of(p.key)?.let { (3 in it.steps && 4 !in it.steps) == f.minor } ?: true

    /** The feel whose bass or chords the piece already plays, note for note: what goes with them. */
    fun goesWith(p: Project): Feel? = FEELS.firstOrNull { f ->
        val band = project(inKey(p, f), "")
        listOf("bassline", "chords").any { id -> val notes = band.patterns.getValue(id).notes.toSet(); p.patterns.values.any { it.notes.isNotEmpty() && it.notes.toSet() == notes } }
    }

    /** The feels offered for [part] of [p], what goes with the piece first. None where a bar is not four beats: the recipes are. */
    fun offered(p: Project, part: Part): List<Feel> {
        if (part == Part.TUNE || Math.abs(p.barBeats - 4.0) > 1e-9) return emptyList()
        val first = goesWith(p)
        return FEELS.filter { part == Part.BEAT || fits(p, it) }.sortedBy { if (it == first) 0 else 1 }
    }

    /** What [add] made: the piece, the new track and its block. */
    class Added(val project: Project, val track: String, val pattern: String)

    /**
     * One part added to [p] as a track of its own: [f]'s beat, bass line or
     * chords in the piece's key, as long as the piece already is, or with no
     * [f] the same sound and an empty block to fill. The first part of a piece
     * with no notes at all brings its tempo, and its key when the piece has none.
     */
    fun add(p: Project, part: Part, f: Feel?): Added {
        val feel = f ?: FEELS.first { it.id == "bright" }
        val band = project(inKey(p, feel), "")
        val from = band.track(part.track)!!
        val inst = band.instruments.getValue(from.instrument)
        val names = p.tracks.map { it.name }
        val name = generateSequence(1) { it + 1 }.map { if (it == 1) from.name else "${from.name} $it" }.first { it !in names }
        val tid = Ids.from(name, p.tracks.map { it.id })
        val iid = Ids.from(if (part == Part.BEAT) "kit" else inst.id, p.instruments.keys)
        val made: Instrument = when (inst) { is WaveInstrument -> inst.copy(id = iid); is DrumInstrument -> inst.copy(id = iid); is SamplerInstrument -> inst.copy(id = iid) }
        val b = band.patterns.getValue(band.arrangement.first { it.track == part.track }.pattern)
        val pid = Ids.from(b.name, p.patterns.keys)
        val called = generateSequence(1) { it + 1 }.map { if (it == 1) b.name else "${b.name} $it" }.first { n -> p.patterns.values.none { it.name == n } }
        val length = if (f == null) 4 * p.barBeats else b.length
        val pat = Pattern(pid, called, length, if (f == null) emptyList() else b.notes)
        val blank = p.patterns.values.all { it.notes.isEmpty() } && p.clips.isEmpty()
        // a drum track with nothing on it yet (a piece started empty has one) is filled, not stood beside a second one
        val waiting = if (part != Part.BEAT || f == null) null else p.tracks.firstOrNull { t ->
            val kit = p.instruments[t.instrument] as? DrumInstrument ?: return@firstOrNull false
            p.arrangement.none { it.track == t.id && p.patterns[it.pattern]?.notes?.isNotEmpty() == true } && kit.pieces.map { it.pitch }.containsAll(b.notes.map { it.pitch })
        }
        val long = if (f == null) null else maxOf(8 * 4.0, Math.ceil((if (blank) 0.0 else p.endBeats) / length - 1e-9) * length)
        if (waiting != null) return Added(p.copy(
            tempo = if (blank) feel.tempo else p.tempo, patterns = p.patterns + (pid to pat),
            arrangement = p.arrangement.filter { it.track != waiting.id } + Placement(waiting.id, pid, 0.0, long),
        ), waiting.id, pid)
        return Added(p.copy(
            tempo = if (blank && f != null) f.tempo else p.tempo, key = if (blank && f != null && part != Part.BEAT) p.key ?: f.key else p.key,
            instruments = p.instruments + (iid to made), patterns = p.patterns + (pid to pat),
            tracks = p.tracks + Track(tid, name, iid), arrangement = p.arrangement + Placement(tid, pid, 0.0, long),
        ), tid, pid)
    }
}
