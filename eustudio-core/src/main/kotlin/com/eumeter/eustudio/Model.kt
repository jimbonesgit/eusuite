package com.eumeter.eustudio

/**
 * A PROJECT, AS THE FILES SAY IT (FORMAT.md is the reference; this is its
 * mirror). Plain values, never changed in place: the editor makes a new
 * project for every edit, so the engine, the files and the screen can each
 * hold the one they were given.
 *
 * Every piece keeps [extra], the keys of its file this version does not know.
 * They are written back as they were: a file made by a later version, or
 * annotated by a helper, loses nothing by passing through the editor.
 */
typealias Extra = Map<String, Any?>

/** One note of a pattern. Times in beats (quarter notes) from the pattern's start; pitch a MIDI number (60 = middle C); velocity 0..1. */
data class Note(
    val start: Double,
    val length: Double,
    val pitch: Int,
    val velocity: Double = 0.8,
    val extra: Extra = emptyMap(),
)

/** What was actually sung or tapped, before the grid: kept beside the notes made from it, never played. */
data class HeardNote(val start: Double, val length: Double, val pitch: Double)

data class Pattern(
    val id: String,
    val name: String,
    /** In beats. Notes starting at or after it are not played. */
    val length: Double = 4.0,
    val notes: List<Note> = emptyList(),
    val heard: List<HeardNote> = emptyList(),
    val extra: Extra = emptyMap(),
)

/** Attack, decay and release in seconds; sustain a level 0..1. */
data class Envelope(
    val attack: Double = 0.01,
    val decay: Double = 0.1,
    val sustain: Double = 0.7,
    val release: Double = 0.15,
    val extra: Extra = emptyMap(),
)

/** A loudness shape drawn by hand: [points] (0..1) spread evenly over [seconds] from the note's start, the last one held. */
data class DrawnEnvelope(val seconds: Double, val points: List<Double>, val extra: Extra = emptyMap())

/** A low-pass filter: [cutoff] in Hz, [resonance] 0..1. */
data class Filter(val cutoff: Double, val resonance: Double = 0.0, val extra: Extra = emptyMap())

sealed interface Instrument {
    val id: String
    val name: String
    /** Linear: 1 leaves the level as it is, 0.5 is half (about 6 dB down). */
    val gain: Double
    /** -1 left, 0 the middle, 1 right. */
    val pan: Double
    val extra: Extra
}

/** One cycle drawn by hand, played at any pitch. */
data class WaveInstrument(
    override val id: String,
    override val name: String,
    /** The cycle: at least 4 values, each -1..1, however many were drawn. */
    val wave: List<Double>,
    val envelope: Envelope = Envelope(),
    val drawnEnvelope: DrawnEnvelope? = null,
    val filter: Filter? = null,
    override val gain: Double = 0.5,
    override val pan: Double = 0.0,
    override val extra: Extra = emptyMap(),
) : Instrument

/** A recording played at pitch. */
data class SamplerInstrument(
    override val id: String,
    override val name: String,
    /** The WAV file, a path inside the project folder ("samples/hum.wav"). */
    val sample: String,
    /** The note at which the recording sounds as it was recorded. */
    val rootPitch: Int = 60,
    /** Where playing starts and ends in the recording, in seconds; no [end] is its end. */
    val start: Double = 0.0,
    val end: Double? = null,
    /** Goes round from [end] to [start] for as long as the note is held. */
    val loop: Boolean = false,
    val envelope: Envelope = Envelope(attack = 0.003, decay = 0.0, sustain = 1.0, release = 0.05),
    override val gain: Double = 0.5,
    override val pan: Double = 0.0,
    override val extra: Extra = emptyMap(),
) : Instrument

/**
 * One sound of a drum kit, made from nothing: a tone that falls in pitch and
 * a breath of noise, both dying away. A kick is nearly all tone, a hat all
 * noise, a snare both.
 */
data class DrumPiece(
    /** The note that plays it. */
    val pitch: Int,
    val name: String,
    /** The tone's resting pitch in Hz. */
    val tune: Double = 60.0,
    /** How far above [tune] the tone starts, as a multiple (2 = starts at three times the pitch), falling within a few hundredths of a second. */
    val sweep: Double = 0.0,
    /** 0 all tone … 1 all noise. */
    val noise: Double = 0.0,
    /** The noise keeps what is above this, in Hz (high = thin and bright). */
    val colour: Double = 1000.0,
    /** Seconds until it has died away. */
    val decay: Double = 0.3,
    val gain: Double = 1.0,
    val extra: Extra = emptyMap(),
)

data class DrumInstrument(
    override val id: String,
    override val name: String,
    val pieces: List<DrumPiece>,
    override val gain: Double = 0.5,
    override val pan: Double = 0.0,
    override val extra: Extra = emptyMap(),
) : Instrument

data class Track(
    val id: String,
    val name: String,
    /** The id of the instrument that plays it; empty for a track that has none and plays only the recordings placed on it. */
    val instrument: String,
    val gain: Double = 1.0,
    val pan: Double = 0.0,
    val mute: Boolean = false,
    val solo: Boolean = false,
    val extra: Extra = emptyMap(),
    /** What its sound passes through, in order, before its gain and pan (Effects.kt). */
    val effects: List<Effect> = emptyList(),
)

/** A pattern placed on a track's timeline. */
data class Placement(
    val track: String,
    val pattern: String,
    /** Where it starts, in beats from the start of the piece. */
    val at: Double,
    /** How long it plays, in beats: longer than the pattern repeats it, shorter cuts it. None is the pattern once. */
    val length: Double? = null,
    val extra: Extra = emptyMap(),
)

/**
 * A recording placed on a track's timeline and played as itself (not at a
 * pitch, as a sampler plays one): a voice, a guitar, a take from the
 * microphone. It goes through its track's effects, gain and pan with
 * whatever else the track plays.
 */
data class Clip(
    val track: String,
    /** The WAV file, a path inside the project folder ("samples/take-1.wav"). */
    val file: String,
    /** Where it starts, in beats from the start of the piece. */
    val at: Double,
    /** Where in the recording playing begins, in seconds: what is before it has been trimmed away (the file is untouched). */
    val start: Double = 0.0,
    /** How much of the recording plays, in seconds. */
    val length: Double,
    val gain: Double = 1.0,
    val extra: Extra = emptyMap(),
)

/** The part of the piece that goes round when looping, in beats. */
data class LoopRange(val from: Double, val to: Double)

data class Project(
    val name: String = "",
    /** Beats (quarter notes) a minute. */
    val tempo: Double = 120.0,
    /** The time signature, [beatsPerBar]/[beatUnit]: 3/4, 6/8. */
    val beatsPerBar: Int = 4,
    val beatUnit: Int = 4,
    /** For people and helpers ("D minor"); nothing plays differently for it. */
    val key: String? = null,
    val masterGain: Double = 0.8,
    val loop: LoopRange? = null,
    val tracks: List<Track> = emptyList(),
    val arrangement: List<Placement> = emptyList(),
    val extra: Extra = emptyMap(),
    /** By id, from `instruments/<id>.json` and `patterns/<id>.json`. */
    val instruments: Map<String, Instrument> = emptyMap(),
    val patterns: Map<String, Pattern> = emptyMap(),
    /** What the whole mix passes through, in order, before the master gain and its ceiling (`master.effects`). */
    val masterEffects: List<Effect> = emptyList(),
    /** The recordings placed on the timeline. */
    val clips: List<Clip> = emptyList(),
) {
    /** A bar's length in beats (quarter notes): 4 in 4/4, 3 in 3/4 and in 6/8. */
    val barBeats: Double get() = beatsPerBar * 4.0 / beatUnit

    /** How long a placement plays, in beats. */
    fun lengthOf(p: Placement): Double = p.length ?: patterns[p.pattern]?.length ?: 0.0

    /** How long a recording on the timeline plays, in beats (its length is in seconds: it does not stretch with the tempo). */
    fun beatsOf(c: Clip): Double = c.length * tempo / 60.0

    /** Where the last placement or recording ends, in beats. */
    val endBeats: Double get() = maxOf(arrangement.maxOfOrNull { it.at + lengthOf(it) } ?: 0.0, clips.maxOfOrNull { it.at + beatsOf(it) } ?: 0.0)

    fun track(id: String?): Track? = tracks.firstOrNull { it.id == id }
}

object Ids {
    private val ok = Regex("[a-z0-9][a-z0-9_-]{0,63}")

    /** An id is a file name: lowercase letters, digits, - and _. */
    fun valid(id: String): Boolean = ok.matches(id)

    /** An id made from a name ("Bass line" → "bass-line"), not one of [taken]. */
    fun from(name: String, taken: Collection<String>): String {
        val base = name.lowercase().map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }.joinToString("")
            .replace(Regex("-+"), "-").trim('-').take(40).ifEmpty { "item" }
        if (base !in taken) return base
        var n = 2
        while ("$base-$n" in taken) n++
        return "$base-$n"
    }
}

object Pitch {
    private val names = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    /** 60 → "C4", 69 → "A4". */
    fun name(pitch: Int): String = names[Math.floorMod(pitch, 12)] + (Math.floorDiv(pitch, 12) - 1)

    fun hz(pitch: Double): Double = 440.0 * Math.pow(2.0, (pitch - 69.0) / 12.0)

    fun ofHz(hz: Double): Double = 69.0 + 12.0 * Math.log(hz / 440.0) / Math.log(2.0)
}
