package com.eumeter.eustudio

import java.io.File

/**
 * AN INSTRUMENT MADE READY TO PLAY: everything the engine needs worked out
 * beforehand (tables, rates per sample, filter numbers), so that playing a
 * note is arithmetic only. Made away from the audio thread, never changed
 * afterwards; a voice that is sounding keeps the one it started with.
 */
sealed class Sound(val gain: Float)

/** Attack, decay and release as what is added or taken per sample. */
class EnvelopeRates(e: Envelope, sampleRate: Int) {
    // Never quicker than a few milliseconds: a level that jumps is heard as a click.
    val attackInc = (1.0 / (maxOf(e.attack, MIN_ATTACK) * sampleRate)).toFloat()
    val decayDec = ((1.0 - e.sustain) / (maxOf(e.decay, MIN_ATTACK) * sampleRate)).toFloat()
    val sustain = e.sustain.toFloat()
    val releaseFrames = (maxOf(e.release, MIN_RELEASE) * sampleRate).toFloat()

    companion object {
        const val MIN_ATTACK = 0.002
        const val MIN_RELEASE = 0.005
    }
}

/**
 * A DRAWN CYCLE AS A SET OF TABLES. Played as drawn, a cycle with corners
 * holds overtones far above what a sample rate can carry once the note is
 * high, and they fold back as false tones. So the cycle is taken apart into
 * its overtones once, and put together again eleven times: with 1, 2, 4 …
 * 1024 of them. A note uses the richest table whose overtones all stay below
 * half the sample rate at its pitch.
 */
class Wavetable(cycle: List<Double>) {
    /** [levels]`[k]` holds overtones 1..2^k; each is [SIZE] + 1 long, the first value again at the end. */
    val levels: Array<FloatArray> = Array(LEVELS) { FloatArray(SIZE + 1) }

    init {
        val n = cycle.size
        val top = minOf((n - 1) / 2, 1 shl (LEVELS - 1))
        // the cycle's overtones (a plain Fourier sum; the angles come from one table)
        val cosN = DoubleArray(n) { Math.cos(2.0 * Math.PI * it / n) }
        val sinN = DoubleArray(n) { Math.sin(2.0 * Math.PI * it / n) }
        val a = DoubleArray(top + 1); val b = DoubleArray(top + 1)
        for (h in 1..top) {
            var sa = 0.0; var sb = 0.0
            var k = 0
            for (i in 0 until n) { sa += cycle[i] * cosN[k]; sb += cycle[i] * sinN[k]; k += h; if (k >= n) k -= n }
            a[h] = 2.0 * sa / n; b[h] = 2.0 * sb / n
        }
        // put together again, each level adding the next octave of overtones to the one before
        val acc = DoubleArray(SIZE)
        var h = 1
        for (level in 0 until LEVELS) {
            val upTo = 1 shl level
            while (h <= upTo && h <= top) {
                val ah = a[h]; val bh = b[h]
                if (ah != 0.0 || bh != 0.0) for (i in 0 until SIZE) {
                    val k = (h * i) and (SIZE - 1)
                    acc[i] += ah * SIN[(k + SIZE / 4) and (SIZE - 1)] + bh * SIN[k]
                }
                h++
            }
            val t = levels[level]
            for (i in 0 until SIZE) t[i] = acc[i].toFloat()
            t[SIZE] = t[0]
        }
    }

    /** The table for a note of [hz]. */
    fun tableFor(hz: Double, sampleRate: Int): FloatArray {
        val room = (sampleRate * 0.5) / hz
        var level = 0
        while (level < LEVELS - 1 && (1 shl (level + 1)) <= room) level++
        return levels[level]
    }

    companion object {
        const val SIZE = 2048
        const val LEVELS = 11
        private val SIN = DoubleArray(SIZE) { Math.sin(2.0 * Math.PI * it / SIZE) }
    }
}

class WaveSound(i: WaveInstrument, val sampleRate: Int) : Sound(i.gain.toFloat()) {
    val table = Wavetable(i.wave)
    val env = EnvelopeRates(i.envelope, sampleRate)
    /** The drawn loudness shape, and how far along it one sample goes; null when there is none. */
    val shape: FloatArray? = i.drawnEnvelope?.points?.map { it.toFloat() }?.toFloatArray()
    val shapeStep: Double = i.drawnEnvelope?.let { (it.points.size - 1).coerceAtLeast(0) / (it.seconds * sampleRate) } ?: 0.0
    val filtered = i.filter != null
    // the filter's numbers (a two-pole low-pass that stays steady at any setting)
    val a1: Float; val a2: Float; val a3: Float
    init {
        val f = i.filter
        if (f != null) {
            val g = Math.tan(Math.PI * minOf(f.cutoff, sampleRate * 0.45) / sampleRate)
            // resonance 0 is a plain low-pass with no peak; 1 rings strongly at the cutoff
            val q = 0.7071 * Math.pow(17.0, f.resonance)
            val k = 1.0 / q
            val x1 = 1.0 / (1.0 + g * (g + k))
            a1 = x1.toFloat(); a2 = (g * x1).toFloat(); a3 = (g * g * x1).toFloat()
        } else { a1 = 0f; a2 = 0f; a3 = 0f }
    }
}

class SampleSound(i: SamplerInstrument, data: WavData?, val sampleRate: Int) : Sound(i.gain.toFloat()) {
    val data: FloatArray = data?.mono ?: FloatArray(0)
    /** How far through the recording one output sample goes at the root pitch. */
    val baseRate: Double = (data?.sampleRate ?: sampleRate).toDouble() / sampleRate
    val root = i.rootPitch
    val start: Int
    /** One past the last sample played. */
    val end: Int
    val loop: Boolean
    val env = EnvelopeRates(i.envelope, sampleRate)
    init {
        val fileRate = data?.sampleRate ?: sampleRate
        val s = (i.start * fileRate).toInt().coerceIn(0, this.data.size)
        val e = (i.end?.let { (it * fileRate).toInt() } ?: this.data.size).coerceIn(s, this.data.size)
        start = s; end = e
        loop = i.loop && e - s > 8
    }
}

class DrumSound(i: DrumInstrument, val sampleRate: Int) : Sound(i.gain.toFloat()) {
    class Piece(p: DrumPiece, sampleRate: Int) {
        val tune = p.tune
        val sweep = p.sweep
        val noise = p.noise.toFloat()
        val gain = p.gain.toFloat()
        val frames = (p.decay * sampleRate).toLong().coerceAtLeast(64)
        /** Per sample: the loudness falls a thousandfold over the piece's decay. */
        val ampMul = Math.exp(-6.9 / frames).toFloat()
        /** Per sample: the pitch falls to rest with a time of 25 thousandths of a second. */
        val sweepMul = Math.exp(-1.0 / (0.025 * sampleRate))
        val colour = (1.0 - Math.exp(-2.0 * Math.PI * minOf(p.colour, sampleRate * 0.45) / sampleRate)).toFloat()
    }

    val pieces: Array<Piece?> = arrayOfNulls(128)
    init { for (p in i.pieces) if (p.pitch in 0..127) pieces[p.pitch] = Piece(p, sampleRate) }
}

/**
 * Instruments made ready once: asked again for an instrument that has not
 * changed, the bank gives the same [Sound] (the tables of a drawn wave are
 * not rebuilt because a note moved somewhere else).
 */
class SoundBank {
    private class Made(val from: Instrument, val rate: Int, val stamp: Long, val sound: Sound)
    private val made = HashMap<String, Made>()

    @Synchronized
    fun soundFor(i: Instrument, folder: File?, sampleRate: Int): Sound {
        val file = if (i is SamplerInstrument && folder != null) ProjectFiles.sampleFile(folder, i.sample)?.takeIf { it.isFile } else null
        val stamp = file?.let { it.lastModified() xor it.length() } ?: 0L
        made[i.id]?.let { if (it.from == i && it.rate == sampleRate && it.stamp == stamp) return it.sound }
        val s: Sound = when (i) {
            is WaveInstrument -> WaveSound(i, sampleRate)
            is SamplerInstrument -> SampleSound(i, file?.let { runCatching { Samples.load(it) }.getOrNull() }, sampleRate)
            is DrumInstrument -> DrumSound(i, sampleRate)
        }
        made[i.id] = Made(i, sampleRate, stamp, s)
        return s
    }

    private class Heard(val stamp: Long, val rate: Int, val data: FloatArray)
    private val recordings = HashMap<String, Heard>()

    /**
     * A recording as the engine plays it on the timeline: one channel at the
     * engine's own rate (one recorded at another rate is brought to it once,
     * here, away from the audio thread). Kept until its file changes. Null
     * when the file is not there or cannot be read.
     */
    @Synchronized
    fun recording(folder: File?, path: String, sampleRate: Int): FloatArray? {
        val file = folder?.let { ProjectFiles.sampleFile(it, path) }?.takeIf { it.isFile } ?: return null
        val stamp = file.lastModified() xor file.length()
        recordings[file.absolutePath]?.let { if (it.stamp == stamp && it.rate == sampleRate) return it.data }
        val wav = runCatching { Samples.load(file) }.getOrNull() ?: return null
        val data = if (wav.sampleRate == sampleRate) wav.mono else {
            val step = wav.sampleRate.toDouble() / sampleRate
            FloatArray((wav.mono.size / step).toInt()) { i ->
                val x = i * step
                val k = x.toInt()
                val a = wav.mono[k]; val b = wav.mono[minOf(k + 1, wav.mono.size - 1)]
                a + (b - a) * (x - k).toFloat()
            }
        }
        recordings[file.absolutePath] = Heard(stamp, sampleRate, data)
        return data
    }

    private val effects = HashMap<String, Fx>()

    /**
     * The running effect for one place in one list ([key]: the track's id, or
     * the master, and the place in its list): the same one again while that
     * place holds the same kind of effect, so what it remembers (an echo still
     * sounding) outlives a change to the project.
     */
    @Synchronized
    fun fxFor(key: String, e: Effect, sampleRate: Int): Fx {
        effects[key]?.let { if (it.sampleRate == sampleRate && it.fits(e)) return it }
        return Fx.make(e, sampleRate).also { effects[key] = it }
    }
}
