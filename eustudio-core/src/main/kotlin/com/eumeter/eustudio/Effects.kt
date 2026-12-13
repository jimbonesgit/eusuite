package com.eumeter.eustudio

/**
 * AN EFFECT, AS THE FILES SAY IT (FORMAT.md, "Effects"): something a track's
 * sound, or the whole mix, passes through on its way out. A track has a list
 * of them and so has the master; the sound goes through the list in order.
 * Every kind may stand in either list. One that is not [on] is passed by as
 * if it were not written: the sound is then exactly what it would be without
 * it, sample for sample.
 */
sealed interface Effect {
    val on: Boolean
    val extra: Extra

    /** The word that names the kind in a file's `"type"`. */
    val type: String
        get() = when (this) {
            is FilterEffect -> "filter"
            is DelayEffect -> "delay"
            is ReverbEffect -> "reverb"
            is CompressorEffect -> "compressor"
            is LimiterEffect -> "limiter"
            is UnknownEffect -> kind
        }

    fun switched(on: Boolean): Effect = when (this) {
        is FilterEffect -> copy(on = on)
        is DelayEffect -> copy(on = on)
        is ReverbEffect -> copy(on = on)
        is CompressorEffect -> copy(on = on)
        is LimiterEffect -> copy(on = on)
        is UnknownEffect -> this
    }

    companion object {
        /** The kinds, in the order they are offered. */
        val TYPES = listOf("filter", "delay", "reverb", "compressor", "limiter")

        /** One of [type] as it is when first added. */
        fun fresh(type: String): Effect? = when (type) {
            "filter" -> FilterEffect()
            "delay" -> DelayEffect()
            "reverb" -> ReverbEffect()
            "compressor" -> CompressorEffect()
            "limiter" -> LimiterEffect()
            else -> null
        }
    }
}

/** Keeps what is below [cutoff] (Hz) when [high] is false (a low-pass), what is above it when true (a high-pass). [resonance] 0..1 is a peak at the cutoff. */
data class FilterEffect(
    val high: Boolean = false,
    val cutoff: Double = 1200.0,
    val resonance: Double = 0.0,
    override val on: Boolean = true,
    override val extra: Extra = emptyMap(),
) : Effect

/**
 * Echoes. Each comes [time] seconds after the one before (or [beats] beats,
 * when that is written: it then follows the tempo), [feedback] times as loud
 * as the one before; the first is [mix] times as loud as the sound itself,
 * which passes untouched.
 */
data class DelayEffect(
    val time: Double = 0.3,
    val beats: Double? = null,
    val feedback: Double = 0.35,
    val mix: Double = 0.3,
    override val on: Boolean = true,
    override val extra: Extra = emptyMap(),
) : Effect {
    /** Seconds between echoes at [tempo]. */
    fun seconds(tempo: Double): Double = (beats?.let { it * 60.0 / tempo } ?: time).coerceIn(MIN_TIME, MAX_TIME)

    companion object {
        const val MIN_TIME = 0.001
        const val MAX_TIME = 2.0
        const val MAX_FEEDBACK = 0.9
    }
}

/** A room. [size] 0..1 is how long it rings (a cupboard to a hall), [damp] 0..1 how fast the ringing loses its brightness, [mix] how loud the room is beside the sound itself, which passes untouched. */
data class ReverbEffect(
    val size: Double = 0.5,
    val damp: Double = 0.5,
    val mix: Double = 0.25,
    override val on: Boolean = true,
    override val extra: Extra = emptyMap(),
) : Effect

/**
 * Evens loud and quiet out. Above [threshold] (a level, 0..1) the loudness
 * rises [ratio] times more slowly (counted the way ears and meters count, in
 * decibels); [attack] and [release] are how fast it takes hold and lets go, in
 * seconds; [gain] makes up afterwards for what was taken.
 */
data class CompressorEffect(
    val threshold: Double = 0.25,
    val ratio: Double = 4.0,
    val attack: Double = 0.01,
    val release: Double = 0.15,
    val gain: Double = 1.0,
    override val on: Boolean = true,
    override val extra: Extra = emptyMap(),
) : Effect

/** Nothing leaves louder than [ceiling] (a level, 0..1): what would is turned down at once, and let up again over [release] seconds. */
data class LimiterEffect(
    val ceiling: Double = 0.9,
    val release: Double = 0.1,
    override val on: Boolean = true,
    override val extra: Extra = emptyMap(),
) : Effect

/**
 * An effect of a kind this version does not know (a later version's, or a
 * misspelt one): never run, said as a problem, and written back exactly as it
 * was found ([extra] holds all of it but its type).
 */
data class UnknownEffect(val kind: String, override val extra: Extra = emptyMap()) : Effect {
    override val on: Boolean get() = false
}

/**
 * AN EFFECT MADE READY TO RUN: its settings worked out as numbers per sample,
 * and what it remembers of the sound that went through (a filter's state, a
 * delay's line, a room's ringing). Made away from the audio thread, with all
 * the memory it will ever need; the engine then only calls [set] (arithmetic,
 * when the project changed) and [process].
 *
 * THE MEMORY OUTLIVES A CHANGE TO THE PROJECT: the bank hands the same one
 * back for the same place in the same track's list (as it does an
 * instrument's tables), so an echo does not stop because a note was moved.
 *
 * Every effect here gives silence for silence, and none ever makes a sample
 * that is not a number.
 *
 * WHAT IS LEFT OF A SOUND ENDS. Inside each effect a value that has died
 * away below [TINY] (180 dB under full: nothing) is set to nothing, sample by
 * sample, so that some time after the sound stops the effect holds exactly
 * nothing and says so ([idle]). The engine does not run an idle effect on
 * silence, which changes no sample: it would have given silence. Because all
 * of this is counted in samples and never in buffers, a piece comes out the
 * same whatever sizes of buffer it is asked for in.
 */
sealed class Fx(val sampleRate: Int) {
    /** The engine it last ran in: one it has not run in before starts it clean. */
    @JvmField var owner: Any? = null
    /** Nothing has gone through since it was made or cleared: the next settings are taken at once, not moved towards. */
    protected var clean = true

    /** Takes its settings from [e] (always of its own kind). Arithmetic only. */
    abstract fun set(e: Effect, tempo: Double)

    /** [n] frames changed in place: one channel in [l], or two in [l] and [r]. */
    abstract fun process(l: FloatArray, r: FloatArray?, n: Int)

    /** Forgets everything that went through. */
    open fun reset() { clean = true }

    /** How many frames it can stay silent and still have sound to come (a delay between two echoes). */
    open val memory: Int get() = 0

    /** It holds nothing at all: silence in would give silence out, and leave it as it is. */
    abstract val idle: Boolean

    /** Whether this one can run [e]: the same kind. */
    abstract fun fits(e: Effect): Boolean

    companion object {
        fun make(e: Effect, sampleRate: Int): Fx = when (e) {
            is FilterEffect -> FilterFx(sampleRate)
            is DelayEffect -> DelayFx(sampleRate)
            is ReverbEffect -> ReverbFx(sampleRate)
            is CompressorEffect -> CompressorFx(sampleRate)
            is LimiterEffect -> LimiterFx(sampleRate)
            is UnknownEffect -> throw IllegalArgumentException("an effect of an unknown kind is never run")
        }

        /** Below this (100 dB under full) an effect's dying sound counts as gone: the piece is over. */
        const val GONE = 1e-5f

        /** Below this, what an effect still holds is set to nothing. */
        const val TINY = 1e-9f

        /** A count of silent samples that means "always": more than any effect is long. */
        const val LONG = 1 shl 28
    }
}

/** A two-pole filter that stays steady at any setting (the one the drawn wave has, here for a whole track or the mix), low-pass or high-pass. */
class FilterFx(sampleRate: Int) : Fx(sampleRate) {
    private var high = false
    private var a1 = 0f; private var a2 = 0f; private var a3 = 0f; private var k = 0f
    private val ic1 = FloatArray(2); private val ic2 = FloatArray(2)

    override fun fits(e: Effect) = e is FilterEffect

    override fun set(e: Effect, tempo: Double) {
        e as FilterEffect
        val g = Math.tan(Math.PI * e.cutoff.coerceIn(20.0, sampleRate * 0.45) / sampleRate)
        val kk = 1.0 / (0.7071 * Math.pow(17.0, e.resonance.coerceIn(0.0, 1.0)))
        val x1 = 1.0 / (1.0 + g * (g + kk))
        a1 = x1.toFloat(); a2 = (g * x1).toFloat(); a3 = (g * g * x1).toFloat(); k = kk.toFloat()
        high = e.high
        clean = false
    }

    override fun process(l: FloatArray, r: FloatArray?, n: Int) { one(l, n, 0); if (r != null) one(r, n, 1) }

    private fun one(x: FloatArray, n: Int, c: Int) {
        var s1 = ic1[c]; var s2 = ic2[c]
        for (i in 0 until n) {
            val v0 = x[i]
            val v3 = v0 - s2
            val v1 = a1 * s1 + a2 * v3
            val v2 = s2 + a2 * s1 + a3 * v3
            s1 = 2f * v1 - s1
            s2 = 2f * v2 - s2
            x[i] = if (high) v0 - k * v1 - v2 else v2
            if (v0 == 0f && s1 < TINY && s1 > -TINY && s2 < TINY && s2 > -TINY) { s1 = 0f; s2 = 0f }
        }
        ic1[c] = s1; ic2[c] = s2
    }

    override val idle: Boolean get() = ic1[0] == 0f && ic2[0] == 0f && ic1[1] == 0f && ic2[1] == 0f

    override fun reset() { super.reset(); ic1.fill(0f); ic2.fill(0f) }
}

/** Echoes: a line as long as the longest time allowed, read behind where it is written. */
class DelayFx(sampleRate: Int) : Fx(sampleRate) {
    private val size = (DelayEffect.MAX_TIME * sampleRate).toInt() + 2
    private val line = arrayOf(FloatArray(size), FloatArray(size))
    private var at = 0
    private var frames = 1
    private var feedback = 0f
    private var mix = 0f
    private var mixNow = 0f
    /** How many samples in a row nothing has been written into the line. */
    private var empty = LONG

    override fun fits(e: Effect) = e is DelayEffect
    override val memory: Int get() = frames
    /** The whole line is nothing (whatever part of it is being read). */
    override val idle: Boolean get() = empty >= size

    override fun set(e: Effect, tempo: Double) {
        e as DelayEffect
        frames = Math.round(e.seconds(tempo) * sampleRate).toInt().coerceIn(1, size - 1)
        feedback = e.feedback.coerceIn(0.0, DelayEffect.MAX_FEEDBACK).toFloat()
        mix = e.mix.coerceIn(0.0, 1.0).toFloat()
        if (clean) mixNow = mix
        clean = false
    }

    override fun process(l: FloatArray, r: FloatArray?, n: Int) {
        val a = line[0]; val b = line[1]
        var w = at
        var m = mixNow
        var run = empty
        // how loud the echoes are moves towards what was set a little with every sample, so a turned knob is not a click
        val to = mix
        for (i in 0 until n) {
            var rd = w - frames
            if (rd < 0) rd += size
            if (m != to) { m += (to - m) * GLIDE; if (m - to < 1e-6f && to - m < 1e-6f) m = to }
            val x = l[i]; val d = a[rd]
            var keep = x + feedback * d
            if (keep < TINY && keep > -TINY) keep = 0f
            a[w] = keep
            l[i] = x + m * d
            var other = 0f
            if (r != null) {
                val y = r[i]; val e = b[rd]
                other = y + feedback * e
                if (other < TINY && other > -TINY) other = 0f
                b[w] = other
                r[i] = y + m * e
            }
            if (keep != 0f || other != 0f) run = 0 else if (run < LONG) run++
            w++
            if (w == size) w = 0
        }
        at = w
        mixNow = m
        empty = run
    }

    override fun reset() { super.reset(); line[0].fill(0f); line[1].fill(0f); at = 0; empty = LONG }

    private companion object { const val GLIDE = 0.002f }
}

/**
 * A room, the plain well-known way (Schroeder's, as tuned in "Freeverb"):
 * eight echoes side by side that feed themselves, each losing a little of its
 * brightness every time round, then four short smearings one after another.
 * The second channel's room is the same a few samples longer everywhere, so
 * the two sides differ as two ears in a room do.
 */
class ReverbFx(sampleRate: Int) : Fx(sampleRate) {
    private class Tank(sampleRate: Int, spread: Int) {
        val combs = Array(COMBS.size) { FloatArray(len(COMBS[it] + spread, sampleRate)) }
        val combAt = IntArray(COMBS.size)
        val combLow = FloatArray(COMBS.size)
        val passes = Array(PASSES.size) { FloatArray(len(PASSES[it] + spread, sampleRate)) }
        val passAt = IntArray(PASSES.size)
        val longest = combs.maxOf { it.size }
        /** How many samples in a row nothing has been written anywhere in it. */
        var empty = LONG

        fun clear() { for (c in combs) c.fill(0f); for (p in passes) p.fill(0f); combAt.fill(0); passAt.fill(0); combLow.fill(0f); empty = LONG }

        fun one(input: Float, feedback: Float, damp: Float): Float {
            var out = 0f
            var nothing = true
            for (c in combs.indices) {
                val buf = combs[c]
                val k = combAt[c]
                val y = buf[k]
                out += y
                var low = y * (1f - damp) + combLow[c] * damp
                if (low < TINY && low > -TINY) low = 0f
                combLow[c] = low
                var keep = input + low * feedback
                if (keep < TINY && keep > -TINY) keep = 0f
                if (keep != 0f) nothing = false
                buf[k] = keep
                combAt[c] = if (k + 1 == buf.size) 0 else k + 1
            }
            for (p in passes.indices) {
                val buf = passes[p]
                val k = passAt[p]
                val y = buf[k]
                val v = -out + y
                var keep = out + y * 0.5f
                if (keep < TINY && keep > -TINY) keep = 0f
                if (keep != 0f) nothing = false
                buf[k] = keep
                passAt[p] = if (k + 1 == buf.size) 0 else k + 1
                out = v
            }
            if (!nothing) empty = 0 else if (empty < LONG) empty++
            return out
        }
    }

    private val left = Tank(sampleRate, 0)
    private val right = Tank(sampleRate, SPREAD)
    private var feedback = 0f
    private var damp = 0f
    private var mix = 0f
    private var mixNow = 0f

    override fun fits(e: Effect) = e is ReverbEffect
    override val memory: Int = left.longest + right.longest
    /** Every line of both rooms has been written with nothing for longer than the longest of them is. */
    override val idle: Boolean get() = left.empty > left.longest && right.empty > right.longest

    override fun set(e: Effect, tempo: Double) {
        e as ReverbEffect
        feedback = (0.7 + 0.28 * e.size.coerceIn(0.0, 1.0)).toFloat()
        damp = (0.4 * e.damp.coerceIn(0.0, 1.0)).toFloat()
        mix = e.mix.coerceIn(0.0, 1.0).toFloat()
        if (clean) mixNow = mix
        clean = false
    }

    override fun process(l: FloatArray, r: FloatArray?, n: Int) {
        var m = mixNow
        val to = mix
        for (i in 0 until n) {
            if (m != to) { m += (to - m) * GLIDE; if (m - to < 1e-6f && to - m < 1e-6f) m = to }
            if (r == null) {
                val x = l[i]
                l[i] = x + m * WET * left.one(x * IN, feedback, damp)
            } else {
                val x = l[i]; val y = r[i]
                val into = (x + y) * IN
                l[i] = x + m * WET * left.one(into, feedback, damp)
                r[i] = y + m * WET * right.one(into, feedback, damp)
            }
        }
        mixNow = m
    }

    override fun reset() { super.reset(); left.clear(); right.clear() }

    private companion object {
        // lengths in samples at 44100 Hz, none a multiple of another, so their echoes never line up into a pitch
        val COMBS = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
        val PASSES = intArrayOf(556, 441, 341, 225)
        const val SPREAD = 23
        const val IN = 0.015f
        const val WET = 3f
        const val GLIDE = 0.002f
        fun len(at44k: Int, sampleRate: Int): Int = maxOf(8, Math.round(at44k.toDouble() * sampleRate / 44100.0).toInt())
    }
}

/** Evens loud and quiet out: follows how loud the sound is (both sides together, so the picture does not lean) and turns down what is over the threshold. */
class CompressorFx(sampleRate: Int) : Fx(sampleRate) {
    private var threshold = 1f
    private var slope = 0.0
    private var up = 0f
    private var down = 0f
    private var gain = 1f
    private var env = 0f

    override fun fits(e: Effect) = e is CompressorEffect

    override fun set(e: Effect, tempo: Double) {
        e as CompressorEffect
        threshold = e.threshold.coerceIn(0.001, 1.0).toFloat()
        slope = 1.0 / e.ratio.coerceIn(1.0, 100.0) - 1.0
        up = (1.0 - Math.exp(-1.0 / (e.attack.coerceIn(0.0001, 10.0) * sampleRate))).toFloat()
        down = (1.0 - Math.exp(-1.0 / (e.release.coerceIn(0.001, 10.0) * sampleRate))).toFloat()
        gain = e.gain.coerceIn(0.0, 16.0).toFloat()
        clean = false
    }

    override fun process(l: FloatArray, r: FloatArray?, n: Int) {
        var e = env
        for (i in 0 until n) {
            var a = l[i]; if (a < 0f) a = -a
            if (r != null) { var b = r[i]; if (b < 0f) b = -b; if (b > a) a = b }
            e += (a - e) * (if (a > e) up else down)
            // a level that has died away is nothing: the follower comes to rest
            if (e < TINY) e = 0f
            if (e > threshold) {
                // over the threshold by so many times: let through only that to the power 1/ratio
                val g = Math.pow((e / threshold).toDouble(), slope).toFloat() * gain
                l[i] *= g
                if (r != null) r[i] *= g
            } else if (gain != 1f) {
                l[i] *= gain
                if (r != null) r[i] *= gain
            }
        }
        env = e
    }

    override val idle: Boolean get() = env == 0f

    override fun reset() { super.reset(); env = 0f }
}

/** A ceiling nothing passes: turned down the instant a sample would, let up slowly. No look-ahead, so nothing is delayed; a sudden peak is caught on its own sample. */
class LimiterFx(sampleRate: Int) : Fx(sampleRate) {
    private var ceiling = 1f
    private var down = 0f
    private var env = 0f

    override fun fits(e: Effect) = e is LimiterEffect

    override fun set(e: Effect, tempo: Double) {
        e as LimiterEffect
        ceiling = e.ceiling.coerceIn(0.01, 1.0).toFloat()
        down = (1.0 - Math.exp(-1.0 / (e.release.coerceIn(0.001, 10.0) * sampleRate))).toFloat()
        clean = false
    }

    override fun process(l: FloatArray, r: FloatArray?, n: Int) {
        var e = env
        val top = ceiling
        for (i in 0 until n) {
            var a = l[i]; if (a < 0f) a = -a
            if (r != null) { var b = r[i]; if (b < 0f) b = -b; if (b > a) a = b }
            // up at once, down slowly: never below the sample in hand
            if (a > e) e = a else e += (a - e) * down
            if (e < TINY) e = 0f
            if (e > top) {
                val g = top / e
                l[i] = (l[i] * g).coerceIn(-top, top)
                if (r != null) r[i] = (r[i] * g).coerceIn(-top, top)
            }
        }
        env = e
    }

    override val idle: Boolean get() = env == 0f

    override fun reset() { super.reset(); env = 0f }
}
