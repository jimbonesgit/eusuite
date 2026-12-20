package com.eumeter.eustudio

import java.io.File

/**
 * A PROJECT LAID OUT FOR PLAYING: every note of every placement as one row
 * (when it starts, for how long, on which track, which pitch, how hard), in
 * the order they start, with the tracks' sounds and levels. Built away from
 * the audio thread from a [Project]; never changed afterwards. The engine is
 * handed a new one whenever the project changes.
 */
class Score private constructor(
    val sampleRate: Int,
    val tempo: Double,
    val trackCount: Int,
    val sounds: Array<Sound?>,
    /** What each track sends left and right: its gain and pan, nothing when muted or when another track is soloed. */
    val trackLeft: FloatArray,
    val trackRight: FloatArray,
    val masterGain: Float,
    /** Each track's effects that are switched on, ready to run, and what each is set to (the same places in both). */
    val trackFx: Array<Array<Fx>>,
    val trackFxSet: Array<Array<Effect>>,
    /** The whole mix's. */
    val masterFx: Array<Fx>,
    val masterFxSet: Array<Effect>,
    /** The recordings on the timeline: which track, from which frame of the piece, for how many, from where in its samples, how loud. */
    val clipCount: Int,
    val clipTrack: IntArray,
    val clipStart: LongArray,
    val clipFrames: IntArray,
    val clipFrom: IntArray,
    val clipData: Array<FloatArray>,
    val clipGain: FloatArray,
    val count: Int,
    val evStart: LongArray,
    val evLength: LongArray,
    val evTrack: IntArray,
    val evPitch: IntArray,
    val evVelocity: FloatArray,
    /** Where the last placement ends, in frames. */
    val endFrame: Long,
    val loopFrom: Long,
    val loopTo: Long,
) {
    val framesPerBeat: Double get() = sampleRate * 60.0 / tempo

    /** The first row starting at or after [frame]. */
    fun firstAt(frame: Long): Int {
        var lo = 0; var hi = count
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (evStart[mid] < frame) lo = mid + 1 else hi = mid }
        return lo
    }

    companion object {
        /** More notes than anyone writes; a stop for a mistaken file (a tiny pattern repeated for a million beats). */
        const val MAX_EVENTS = 2_000_000

        val EMPTY: Score = build(Project(), null)

        fun build(project: Project, folder: File?, sampleRate: Int = 44100, bank: SoundBank = SoundBank()): Score {
            val tracks = project.tracks.take(ProjectFiles.MAX_TRACKS)
            val fpb = sampleRate * 60.0 / project.tempo
            val anySolo = tracks.any { it.solo }
            val sounds = arrayOfNulls<Sound>(tracks.size)
            val left = FloatArray(tracks.size); val right = FloatArray(tracks.size)
            tracks.forEachIndexed { n, t ->
                val inst = project.instruments[t.instrument]
                sounds[n] = inst?.let { bank.soundFor(it, folder, sampleRate) }
                val heard = !t.mute && (!anySolo || t.solo)
                // one pan for the track and its instrument together; the middle plays both sides in full
                val pan = (t.pan + (inst?.pan ?: 0.0)).coerceIn(-1.0, 1.0)
                val g = if (heard) t.gain else 0.0
                left[n] = (g * if (pan > 0) 1.0 - pan else 1.0).toFloat()
                right[n] = (g * if (pan < 0) 1.0 + pan else 1.0).toFloat()
            }
            // the effects that are on; one that is off is not there at all, so the sound is exactly what it is without it
            fun ready(list: List<Effect>, key: String): Pair<Array<Fx>, Array<Effect>> {
                val on = list.withIndex().filter { it.value.on }
                return Array(on.size) { bank.fxFor("$key:${on[it].index}", on[it].value, sampleRate) } to Array(on.size) { on[it].value }
            }
            val trackFx = tracks.map { ready(it.effects, "t:${it.id}") }
            val masterFx = ready(project.masterEffects, "m")
            // the recordings: each as the samples it plays, from which of them, and for how many frames (never past its end)
            class Cl(val track: Int, val start: Long, val frames: Int, val from: Int, val data: FloatArray, val gain: Float)
            val cls = ArrayList<Cl>()
            for (c in project.clips) {
                val track = tracks.indexOfFirst { it.id == c.track }
                val data = if (track < 0) null else bank.recording(folder, c.file, sampleRate)
                if (data == null) continue
                val from = Math.round(c.start * sampleRate).toInt().coerceIn(0, data.size)
                val frames = Math.round(c.length * sampleRate).toInt().coerceIn(0, data.size - from)
                if (frames > 0) cls += Cl(track, Math.round(c.at * fpb), frames, from, data, c.gain.toFloat())
            }
            class Ev(val start: Long, val length: Long, val track: Int, val pitch: Int, val velocity: Float)
            val evs = ArrayList<Ev>()
            placements@ for (pl in project.arrangement) {
                val track = tracks.indexOfFirst { it.id == pl.track }
                val pattern = project.patterns[pl.pattern]
                if (track < 0 || pattern == null || pattern.length <= 0.0) continue
                val span = pl.length ?: pattern.length
                var rep = 0
                while (rep * pattern.length < span) {
                    val base = rep * pattern.length
                    for (n in pattern.notes) {
                        if (n.start >= pattern.length || base + n.start >= span) continue
                        // a note still sounding where its placement ends is let go there
                        val end = minOf(base + n.start + n.length, span)
                        val start = Math.round((pl.at + base + n.start) * fpb)
                        evs += Ev(start, maxOf(1L, Math.round((pl.at + end) * fpb) - start), track, n.pitch, n.velocity.toFloat())
                        if (evs.size >= MAX_EVENTS) break@placements
                    }
                    rep++
                }
            }
            evs.sortWith(compareBy<Ev> { it.start }.thenBy { it.track }.thenBy { it.pitch })
            val end = Math.round(project.endBeats * fpb)
            // looping with no range written goes round the whole piece, to the end of its last bar
            val bar = project.barBeats
            val whole = Math.round(maxOf(bar, Math.ceil(project.endBeats / bar - 1e-9) * bar) * fpb)
            val from = project.loop?.let { Math.round(it.from * fpb) } ?: 0L
            val to = project.loop?.let { Math.round(it.to * fpb) } ?: whole
            return Score(
                sampleRate, project.tempo, tracks.size, sounds, left, right, project.masterGain.toFloat(),
                Array(tracks.size) { trackFx[it].first }, Array(tracks.size) { trackFx[it].second }, masterFx.first, masterFx.second,
                cls.size, IntArray(cls.size) { cls[it].track }, LongArray(cls.size) { cls[it].start }, IntArray(cls.size) { cls[it].frames },
                IntArray(cls.size) { cls[it].from }, Array(cls.size) { cls[it].data }, FloatArray(cls.size) { cls[it].gain }, evs.size,
                LongArray(evs.size) { evs[it].start }, LongArray(evs.size) { evs[it].length }, IntArray(evs.size) { evs[it].track },
                IntArray(evs.size) { evs[it].pitch }, FloatArray(evs.size) { evs[it].velocity },
                end, from, if (to > from) to else from + 1,
            )
        }
    }
}

/**
 * THE ENGINE: turns a [Score] into sound, a buffer at a time, when asked
 * ([render] is pulled by whoever owns the audio line, or by the offline
 * renderer; the engine never waits for anything).
 *
 * WHAT THE RENDER LOOP MAY NOT DO: allocate, lock, or touch a file. Every
 * voice, every bus and the note queue exist from the start; a new score
 * arrives as one reference; play, stop and seek are flags read at the top of
 * a block. So a buffer always arrives on time, and the same score always
 * renders the same samples.
 *
 * NO CLICKS: a note starts on its exact sample and rises from nothing (never
 * faster than 2 ms); it ends by falling, never by stopping (5 ms at least);
 * stopping the transport lets the sounding notes fall the same way; a track's
 * level, when it changes, moves across a block instead of jumping.
 */
class Engine(val sampleRate: Int = 44100, voices: Int = 96) {

    private class Voice {
        var active = false
        /** Played by hand (keyboard, MIDI) and not by the transport: held until its note-off. */
        var live = false
        var track = 0
        var pitch = 0
        var sound: Sound? = null
        /** Frames still to wait, inside the block being rendered, before the first sample. */
        var delay = 0
        /** Frames until the note is let go. */
        var hold = 0L
        var age = 0L
        var velocity = 0f
        var born = 0L

        // envelope: 0 rising, 1 falling to the sustain, 2 held, 3 let go
        var stage = 0
        var level = 0f
        var releaseDec = 0f

        // drawn wave
        var table: FloatArray = NO_TABLE
        var phase = 0.0
        var inc = 0.0
        var ic1 = 0f
        var ic2 = 0f
        var shapePos = 0.0

        // sampler
        var pos = 0.0
        var rate = 0.0

        // drums
        var piece: DrumSound.Piece? = null
        var amp = 0f
        var sweep = 0.0
        var seed = 1
        var low = 0f
    }

    private val pool = Array(voices) { Voice() }
    private val mono = FloatArray(BLOCK)
    private val bus = Array(ProjectFiles.MAX_TRACKS) { FloatArray(BLOCK) }
    private val busUsed = BooleanArray(ProjectFiles.MAX_TRACKS)
    private val nowLeft = FloatArray(ProjectFiles.MAX_TRACKS)
    private val nowRight = FloatArray(ProjectFiles.MAX_TRACKS)
    private var nowMaster = 0f
    private var primed = false

    // THE EFFECTS. A track's run on its bus before its gain and pan; the master's on the whole mix before the master gain.
    // An effect goes on sounding after what fed it has stopped (an echo, a room), so a list is run whenever something
    // goes into it and for as long afterwards as any effect in it still holds something (Fx.idle). Beside that, for the
    // one question "is the piece over": a list is still RINGING until nothing above a whisper has come out of it for
    // longer than it can hold a sound unheard (the gap between two echoes).
    private val fxQuiet = IntArray(ProjectFiles.MAX_TRACKS)
    private val fxMemory = IntArray(ProjectFiles.MAX_TRACKS)
    private var masterQuiet = 0
    private var masterMemory = 0
    private val mixL = FloatArray(BLOCK)
    private val mixR = FloatArray(BLOCK)

    // THE RECORDINGS ON THE TIMELINE are not voices: where the transport is says which samples of each are due, so a
    // seek, a loop or a new score needs nothing done. So that they never begin or end with a click: each fades over its
    // own first and last moment, the whole fades in from wherever the transport starts or comes round to, and when
    // the transport stops what was sounding is played on for one more moment, falling.
    private var sinceStart = 0
    private var tailFrom = 0L
    private var tailLeft = 0

    /**
     * The recordings due between [from] and [until] (frames of the piece) into their tracks' buses, the first of
     * them at [at] in the block of [n]. [falling] counts down the frames of a fade to nothing after a stop (0: none).
     */
    private fun clips(s: Score, from: Long, until: Long, at: Int, n: Int, falling: Int) {
        for (c in 0 until s.clipCount) {
            val cs = s.clipStart[c]
            val ce = cs + s.clipFrames[c]
            if (ce <= from || cs >= until) continue
            val t = s.clipTrack[c]
            if (t >= bus.size) continue
            val b = bus[t]
            if (!busUsed[t]) { java.util.Arrays.fill(b, 0, n, 0f); busUsed[t] = true }
            val a = maxOf(from, cs); val z = minOf(until, ce)
            val data = s.clipData[c]
            val g = s.clipGain[c]
            var k = s.clipFrom[c] + (a - cs).toInt()
            var o = at + (a - from).toInt()
            var f = a
            while (f < z) {
                // its own edges; the transport's start or coming round; before the loop comes round; after a stop
                var w = minOf(f - cs + 1, ce - f).toFloat() / CLIP_FADE
                if (falling > 0) w = minOf(w, (falling - (f - from)).toFloat() / CLIP_FADE)
                else {
                    w = minOf(w, (sinceStart + (f - from) + 1).toFloat() / CLIP_FADE)
                    if (looping) w = minOf(w, (s.loopTo - f).toFloat() / CLIP_FADE)
                }
                b[o] += data[k] * g * (if (w >= 1f) 1f else if (w <= 0f) 0f else w)
                k++; o++; f++
            }
        }
    }

    /** Takes a new score's effects in hand: one this engine has not run before starts clean, and each is set to what the project now says. */
    private fun takeEffects(s: Score) {
        for (t in 0 until s.trackCount) {
            val list = s.trackFx[t]
            var memory = BLOCK
            for (k in list.indices) {
                val f = list[k]
                if (f.owner !== this) { f.reset(); f.owner = this }
                f.set(s.trackFxSet[t][k], s.tempo)
                memory += f.memory
            }
            fxMemory[t] = memory; fxQuiet[t] = 0
        }
        var memory = BLOCK
        for (k in s.masterFx.indices) {
            val f = s.masterFx[k]
            if (f.owner !== this) { f.reset(); f.owner = this }
            f.set(s.masterFxSet[k], s.tempo)
            memory += f.memory
        }
        masterMemory = memory; masterQuiet = 0
    }

    private fun idle(list: Array<Fx>): Boolean {
        for (k in list.indices) if (!list[k].idle) return false
        return true
    }

    /** The loudest of the first [n] values of [x]. */
    private fun loudest(x: FloatArray, n: Int): Float {
        var top = 0f
        for (i in 0 until n) { val a = if (x[i] < 0f) -x[i] else x[i]; if (a > top) top = a }
        return top
    }

    private var score: Score = Score.EMPTY
    @Volatile private var nextScore: Score? = null
    private var pos = 0L
    private var cursor = 0
    private var wasPlaying = false
    private var clock = 0L
    private var liveSeed = 12345
    /** The least a note played by hand sounds before it may be let go: a twentieth of a second. */
    private val leastLive = sampleRate / 20L

    // ── what other threads say ───────────────────────────────────────────

    @Volatile var playing = false
        private set
    /** Goes round the score's loop range instead of running on to the end. */
    @Volatile var looping = false
    @Volatile private var seekTo = -1.0
    @Volatile private var positionFrames = 0L
    @Volatile private var beatFrames = 22050.0
    /** The loudest sample since [resetPeak], before the master's soft ceiling: above 0.8 the ceiling was shaping the sound. */
    @Volatile var peak = 0f
        private set

    fun resetPeak() { peak = 0f }

    // A recording played as itself, beside whatever else sounds: listening back to a take before anything is made of it.
    // Past the master and its ceiling, so it is heard as it was recorded; handed over whole, nothing copied or allocated here.
    @Volatile private var nextListen: FloatArray? = null
    @Volatile private var stopListen = false
    private var listen: FloatArray? = null
    private var listenPos = 0
    /** Frames left of the short fade a stop ends with; 0 while it plays on. */
    private var listenFade = 0
    /** A recording given to [listen] is still sounding. */
    @Volatile var listening = false
        private set

    /** Plays [mono] (one channel, at this engine's rate) once from its start, in both ears. A second call starts over with the new one. */
    fun listen(mono: FloatArray) { stopListen = false; listening = true; nextListen = mono }

    /** Ends it, over a few milliseconds so the cut is not a click. */
    fun stopListening() { stopListen = true }

    /** Where the transport is, in beats. */
    val positionBeats: Double get() = positionFrames / beatFrames

    fun setScore(s: Score) { nextScore = s }

    fun play() { playing = true }
    fun stop() { playing = false }
    fun seekBeats(beats: Double) { seekTo = maxOf(0.0, beats) }

    // Notes played by hand: a small ring written by the window's and the MIDI
    // thread (one at a time) and emptied by the audio thread.
    private val ring = LongArray(RING)
    @Volatile private var ringWrite = 0
    private var ringRead = 0
    private val ringLock = Any()

    private fun say(kind: Int, track: Int, pitch: Int, velocity: Float) {
        synchronized(ringLock) {
            val w = ringWrite
            ring[w and (RING - 1)] = (kind.toLong() shl 48) or ((track and 0xFF).toLong() shl 40) or ((pitch and 0x7F).toLong() shl 32) or
                (java.lang.Float.floatToRawIntBits(velocity).toLong() and 0xFFFFFFFFL)
            ringWrite = w + 1
        }
    }

    /** Sounds a note on the track at [track] (its place in the project's list) until [noteOff]. */
    fun noteOn(track: Int, pitch: Int, velocity: Float = 0.8f) = say(1, track, pitch, velocity)
    fun noteOff(track: Int, pitch: Int) = say(0, track, pitch, 0f)
    /** Lets go of every note played by hand. */
    fun allNotesOff() = say(2, 0, 0, 0f)

    // ── rendering ────────────────────────────────────────────────────────

    /**
     * Fills [buffer] with the next [frames] frames, left and right in turn
     * (so [buffer] holds at least 2 × [frames] values). Called by one thread.
     */
    fun render(buffer: FloatArray, frames: Int) {
        var done = 0
        while (done < frames) {
            val n = minOf(BLOCK, frames - done)
            block(buffer, done * 2, n)
            done += n
        }
    }

    private fun block(out: FloatArray, off: Int, n: Int) {
        nextScore?.let { s ->
            nextScore = null
            // the place in the piece is kept in beats: a new tempo moves the frame, not the music
            if (s.framesPerBeat != score.framesPerBeat) pos = Math.round(pos / score.framesPerBeat * s.framesPerBeat)
            score = s
            cursor = s.firstAt(pos)
            beatFrames = s.framesPerBeat
            takeEffects(s)
        }
        val s = score
        val seek = seekTo
        if (seek >= 0.0) {
            seekTo = -1.0
            pos = Math.round(seek * s.framesPerBeat)
            cursor = s.firstAt(pos)
            releaseTransport()
            sinceStart = 0
        }
        val play = playing
        if (play && !wasPlaying) {
            // Play at the end of the piece starts it again
            if (!looping && pos >= s.endFrame) pos = 0
            cursor = s.firstAt(pos)
            sinceStart = 0; tailLeft = 0
        }
        if (!play && wasPlaying) { releaseTransport(); tailFrom = pos; tailLeft = CLIP_FADE }
        wasPlaying = play

        while (ringRead != ringWrite) {
            val m = ring[ringRead and (RING - 1)]
            ringRead++
            val kind = (m ushr 48).toInt()
            val track = ((m ushr 40) and 0xFF).toInt()
            val pitch = ((m ushr 32) and 0x7F).toInt()
            when (kind) {
                1 -> if (track < s.trackCount) start(s.sounds[track], track, pitch, java.lang.Float.intBitsToFloat(m.toInt()), 0, Long.MAX_VALUE, true, liveSeed++)
                0 -> for (v in pool) if (v.active && v.live && v.track == track && v.pitch == pitch && v.stage != 3) letGo(v)
                else -> for (v in pool) if (v.active && v.live && v.stage != 3) letGo(v)
            }
        }

        if (play) {
            var at = 0
            var left = n
            val loop = looping
            while (left > 0) {
                if (loop && pos >= s.loopTo) { pos = s.loopFrom; cursor = s.firstAt(pos); sinceStart = 0 }
                val span = if (loop) minOf(left.toLong(), s.loopTo - pos).toInt() else left
                val until = pos + span
                while (cursor < s.count && s.evStart[cursor] < until) {
                    val c = cursor++
                    val t = s.evTrack[c]
                    start(s.sounds[t], t, s.evPitch[c], s.evVelocity[c], at + (s.evStart[c] - pos).toInt(), s.evLength[c], false, c * 31 + 7)
                }
                if (s.clipCount > 0) clips(s, pos, until, at, n, 0)
                if (sinceStart < CLIP_FADE) sinceStart += span
                pos = until; at += span; left -= span
            }
        } else if (tailLeft > 0) {
            // just stopped: the recordings that were sounding fall away over a moment instead of being cut
            val span = minOf(n, tailLeft)
            if (s.clipCount > 0) clips(s, tailFrom, tailFrom + span, 0, n, tailLeft)
            tailFrom += span; tailLeft -= span
        }

        // the voices, each into its track's bus
        var transportSounding = false
        for (v in pool) {
            if (!v.active) continue
            if (!v.live) transportSounding = true
            if (v.delay >= n) { v.delay -= n; continue }
            val from = v.delay
            v.delay = 0
            java.util.Arrays.fill(mono, 0, n, 0f)
            when (val snd = v.sound) {
                is WaveSound -> wave(v, snd, from, n)
                is SampleSound -> sample(v, snd, from, n)
                is DrumSound -> drum(v, from, n)
                null -> v.active = false
            }
            val t = v.track
            if (t < bus.size) {
                val b = bus[t]
                if (!busUsed[t]) { java.util.Arrays.fill(b, 0, n, 0f); busUsed[t] = true }
                val g = (v.sound?.gain ?: 0f) * v.velocity
                for (i in from until n) b[i] += mono[i] * g
            }
        }

        // the tracks into the master, their levels moving across the block when they changed
        java.util.Arrays.fill(out, off, off + n * 2, 0f)
        val inv = 1f / n
        var ringing = false
        for (t in 0 until bus.size) {
            val toL = if (t < s.trackCount) s.trackLeft[t] else 0f
            val toR = if (t < s.trackCount) s.trackRight[t] else 0f
            if (!primed) { nowLeft[t] = toL; nowRight[t] = toR }
            // the track's effects, on its bus: while notes feed it, and afterwards for as long as it still sounds
            if (t < s.trackCount) {
                val list = s.trackFx[t]
                val fed = busUsed[t]
                if (list.isNotEmpty() && (fed || !idle(list))) {
                    val b = bus[t]
                    if (!fed) java.util.Arrays.fill(b, 0, n, 0f)
                    for (k in list.indices) list[k].process(b, null, n)
                    if (fed || loudest(b, n) >= Fx.GONE) fxQuiet[t] = 0 else if (fxQuiet[t] < fxMemory[t]) fxQuiet[t] += n
                    if (fxQuiet[t] < fxMemory[t]) ringing = true
                    busUsed[t] = true
                }
            }
            if (busUsed[t]) {
                val b = bus[t]
                var l = nowLeft[t]; var r = nowRight[t]
                val dl = (toL - l) * inv; val dr = (toR - r) * inv
                var o = off
                for (i in 0 until n) { l += dl; r += dr; out[o] += b[i] * l; out[o + 1] += b[i] * r; o += 2 }
                busUsed[t] = false
            }
            nowLeft[t] = toL; nowRight[t] = toR
        }
        // the whole mix's effects, before the master gain
        if (s.masterFx.isNotEmpty()) {
            var fed = false
            for (i in off until off + n * 2) if (out[i] != 0f) { fed = true; break }
            val list = s.masterFx
            if (fed || !idle(list)) {
                var o = off
                for (i in 0 until n) { mixL[i] = out[o]; mixR[i] = out[o + 1]; o += 2 }
                for (k in list.indices) list[k].process(mixL, mixR, n)
                if (fed || loudest(mixL, n) >= Fx.GONE || loudest(mixR, n) >= Fx.GONE) masterQuiet = 0 else if (masterQuiet < masterMemory) masterQuiet += n
                if (masterQuiet < masterMemory) ringing = true
                o = off
                for (i in 0 until n) { out[o] = mixL[i]; out[o + 1] = mixR[i]; o += 2 }
            }
        }
        if (!primed) { nowMaster = s.masterGain; primed = true }
        var m = nowMaster
        val dm = (s.masterGain - m) * inv
        var top = peak
        for (i in off until off + n * 2) {
            if ((i - off) and 1 == 0) m += dm
            val x = out[i] * m
            val a = if (x < 0) -x else x
            if (a > top) top = a
            // the ceiling: untouched below 0.8, bent smoothly towards 1 above it, never past 1
            out[i] = if (a <= CEILING_KNEE) x else {
                val bent = CEILING_KNEE + (1f - CEILING_KNEE) * Math.tanh(((a - CEILING_KNEE) / (1f - CEILING_KNEE)).toDouble()).toFloat()
                if (x < 0) -bent else bent
            }
        }
        nowMaster = s.masterGain
        peak = top

        nextListen?.let { nextListen = null; listen = it; listenPos = 0; listenFade = 0; listening = true }
        val heard = listen
        if (heard == null) stopListen = false
        else {
            if (stopListen) { stopListen = false; if (listenFade == 0) listenFade = LISTEN_FADE }
            var o = off
            for (i in 0 until n) {
                if (listenPos >= heard.size) { listen = null; break }
                var y = heard[listenPos++]
                if (listenFade > 0) {
                    listenFade--
                    y *= listenFade.toFloat() / LISTEN_FADE
                    if (listenFade == 0) listenPos = heard.size
                }
                out[o] = (out[o] + y).coerceIn(-1f, 1f); out[o + 1] = (out[o + 1] + y).coerceIn(-1f, 1f)
                o += 2
            }
            if (listenPos >= heard.size) listen = null
            if (listen == null && nextListen == null) listening = false
        }

        // the piece is over when its last placement has ended, its last note has died away and its last echo with it
        if (play && !looping && pos >= s.endFrame && !transportSounding && !ringing) playing = false
        positionFrames = pos
    }

    private fun releaseTransport() { for (v in pool) if (v.active && !v.live && v.stage != 3) letGo(v) }

    private fun letGo(v: Voice) {
        val snd = v.sound
        val frames = when (snd) { is WaveSound -> snd.env.releaseFrames; is SampleSound -> snd.env.releaseFrames; else -> 0f }
        // a drum piece is one stroke: it rings out whatever the note's length
        if (snd is DrumSound) { v.hold = Long.MAX_VALUE; return }
        // A NOTE PLAYED BY HAND IS ALWAYS HEARD ("Hear it" was silent until 2026-12-20): let go in the same block it began
        // in, its envelope had not risen at all and the voice was thrown away unheard. It sounds for a moment, then falls.
        if (v.live) {
            val sounded = Long.MAX_VALUE - v.hold
            if (sounded < leastLive) { v.hold = leastLive - sounded; return }
        }
        v.stage = 3
        v.releaseDec = if (frames > 0f) v.level / frames else 1f
        if (v.level <= 0f) v.active = false
    }

    private fun start(sound: Sound?, track: Int, pitch: Int, velocity: Float, delay: Int, hold: Long, live: Boolean, seed: Int) {
        if (sound == null || velocity <= 0f) return
        // a free voice; when all are sounding, the one let go longest ago, or else the oldest
        var v: Voice? = null
        for (c in pool) if (!c.active) { v = c; break }
        if (v == null) {
            for (c in pool) if (c.stage == 3 && (v == null || c.born < v.born)) v = c
            if (v == null) for (c in pool) if (v == null || c.born < v.born) v = c
        }
        v!!
        v.active = true; v.live = live; v.track = track; v.pitch = pitch; v.sound = sound
        v.delay = delay; v.hold = hold; v.age = 0; v.velocity = velocity; v.born = clock++
        v.stage = 0; v.level = 0f; v.releaseDec = 0f
        when (sound) {
            is WaveSound -> {
                val hz = Pitch.hz(pitch.toDouble())
                v.table = sound.table.tableFor(hz, sampleRate)
                v.phase = 0.0; v.inc = hz / sampleRate
                v.ic1 = 0f; v.ic2 = 0f; v.shapePos = 0.0
            }
            is SampleSound -> {
                v.pos = sound.start.toDouble()
                v.rate = sound.baseRate * Math.pow(2.0, (pitch - sound.root) / 12.0)
                if (sound.end - sound.start < 2) v.active = false
            }
            is DrumSound -> {
                val p = sound.pieces[pitch]
                if (p == null) { v.active = false; return }
                v.piece = p; v.phase = 0.0; v.amp = 1f; v.sweep = 1.0; v.low = 0f
                v.seed = if (seed == 0) 1 else seed
            }
        }
    }

    /** One step of the rise, fall, hold and letting go; false once the voice has died away. */
    private fun envelope(v: Voice, e: EnvelopeRates): Boolean {
        if (v.hold-- == 0L && v.stage != 3) {
            v.stage = 3
            v.releaseDec = v.level / e.releaseFrames
        }
        when (v.stage) {
            0 -> { v.level += e.attackInc; if (v.level >= 1f) { v.level = 1f; v.stage = 1 } }
            1 -> { v.level -= e.decayDec; if (v.level <= e.sustain) { v.level = e.sustain; v.stage = 2 } }
            3 -> { v.level -= v.releaseDec; if (v.level <= 0f) { v.level = 0f; return false } }
        }
        // a sustain of nothing: the note has ended by itself
        return !(v.stage == 2 && v.level <= 0f)
    }

    private fun wave(v: Voice, s: WaveSound, from: Int, n: Int) {
        val t = v.table
        val shape = s.shape
        for (i in from until n) {
            if (!envelope(v, s.env)) { v.active = false; return }
            val x = v.phase * Wavetable.SIZE
            val k = x.toInt()
            var y = t[k] + (t[k + 1] - t[k]) * (x - k).toFloat()
            v.phase += v.inc
            if (v.phase >= 1.0) v.phase -= 1.0
            if (s.filtered) {
                val v3 = y - v.ic2
                val v1 = s.a1 * v.ic1 + s.a2 * v3
                val v2 = v.ic2 + s.a2 * v.ic1 + s.a3 * v3
                v.ic1 = 2f * v1 - v.ic1
                v.ic2 = 2f * v2 - v.ic2
                y = v2
            }
            var g = v.level
            if (shape != null) {
                val p = v.shapePos
                val a = p.toInt()
                g *= if (a >= shape.size - 1) shape[shape.size - 1] else shape[a] + (shape[a + 1] - shape[a]) * (p - a).toFloat()
                v.shapePos = p + s.shapeStep
            }
            mono[i] = y * g
        }
    }

    private fun sample(v: Voice, s: SampleSound, from: Int, n: Int) {
        val d = s.data
        val last = s.end - 1
        val span = (last - s.start).toDouble()
        for (i in from until n) {
            if (!envelope(v, s.env)) { v.active = false; return }
            if (v.pos >= last) {
                if (s.loop) { v.pos -= span; if (v.pos >= last || v.pos < s.start) v.pos = s.start.toDouble() }
                else { v.active = false; return }
            }
            val k = v.pos.toInt()
            var y = d[k] + (d[k + 1] - d[k]) * (v.pos - k).toFloat()
            // a recording that is cut off, not looped, is faded over its last moment so its end is not a click
            if (!s.loop) { val rest = (last - v.pos) / v.rate; if (rest < END_FADE) y *= (rest / END_FADE).toFloat() }
            v.pos += v.rate
            mono[i] = y * v.level
        }
    }

    private fun drum(v: Voice, from: Int, n: Int) {
        val p = v.piece ?: run { v.active = false; return }
        val total = p.frames
        val fadeFrom = total - total / 10
        val rise = sampleRate / 1000f
        var seed = v.seed
        for (i in from until n) {
            if (v.age >= total) { v.active = false; break }
            val hz = p.tune * (1.0 + p.sweep * v.sweep)
            v.sweep *= p.sweepMul
            val tone = Math.sin(2.0 * Math.PI * v.phase).toFloat()
            v.phase += hz / sampleRate
            if (v.phase >= 1.0) v.phase -= 1.0
            // noise from a small shift generator, seeded per note so a render repeats exactly
            seed = seed xor (seed shl 13); seed = seed xor (seed ushr 17); seed = seed xor (seed shl 5)
            val white = seed * (1f / 2147483648f)
            v.low += p.colour * (white - v.low)
            var y = ((1f - p.noise) * tone + p.noise * (white - v.low)) * v.amp * p.gain
            v.amp *= p.ampMul
            if (v.age < rise) y *= v.age / rise
            if (v.age > fadeFrom) y *= (total - v.age).toFloat() / (total - fadeFrom)
            v.age++
            mono[i] = y
        }
        v.seed = seed
    }

    companion object {
        /** The engine works in pieces of at most this many frames. */
        const val BLOCK = 256
        private const val RING = 256
        private const val END_FADE = 96.0
        private const val LISTEN_FADE = 256
        /** Frames over which a recording on the timeline fades at its edges and at the transport's starts and stops (about 6 ms). */
        private const val CLIP_FADE = 256
        const val CEILING_KNEE = 0.8f
        private val NO_TABLE = FloatArray(Wavetable.SIZE + 1)
    }
}

/** What an offline render gave. */
class Rendered(val samples: FloatArray, val frames: Int, val sampleRate: Int, val peak: Float) {
    val seconds: Double get() = frames.toDouble() / sampleRate
}

/**
 * THE WHOLE PIECE AT ONCE, with no audio device: the same engine, pulled as
 * fast as it will go from the first beat until the last note has died away.
 * The same project always gives the same samples.
 */
object Render {
    /** Never longer than this after the last placement ends: a note with an endless release would otherwise never finish. */
    private const val TAIL_SECONDS = 30

    fun score(score: Score): Rendered {
        val engine = Engine(score.sampleRate)
        engine.setScore(score)
        engine.play()
        var buf = FloatArray(maxOf(4096, ((score.endFrame + score.sampleRate * 2L) * 2).coerceAtMost(1 shl 28).toInt()))
        var frames = 0
        val limit = score.endFrame + TAIL_SECONDS.toLong() * score.sampleRate
        val piece = FloatArray(Engine.BLOCK * 2)
        do {
            engine.render(piece, Engine.BLOCK)
            if ((frames + Engine.BLOCK) * 2 > buf.size) buf = buf.copyOf(buf.size * 2)
            System.arraycopy(piece, 0, buf, frames * 2, Engine.BLOCK * 2)
            frames += Engine.BLOCK
        } while (engine.playing && frames < limit)
        return Rendered(buf, frames, score.sampleRate, engine.peak)
    }

    fun project(project: Project, folder: File?, sampleRate: Int = 44100): Rendered = score(Score.build(project, folder, sampleRate))

    /** What a render gave, in words: its length and how loud it got (said so that something is turned down instead of leaving the ceiling to squash it). */
    fun said(r: Rendered): String =
        "${Json.number(Math.round(r.seconds * 100.0) / 100.0)} seconds, loudest sample ${Json.number(Math.round(r.peak * 1000.0) / 1000.0)}" + when {
            r.peak > 1f -> " (too loud: the master's ceiling is squashing it; lower a gain)"
            r.peak > Engine.CEILING_KNEE -> " (loud: the peaks are being rounded off by the master's ceiling)"
            r.peak == 0f -> " (silent)"
            else -> ""
        }

    fun toWav(project: Project, folder: File?, out: File, sampleRate: Int = 44100): Rendered {
        val r = project(project, folder, sampleRate)
        Wav.write(out, r.samples, 2, r.sampleRate, r.frames * 2)
        return r
    }
}
