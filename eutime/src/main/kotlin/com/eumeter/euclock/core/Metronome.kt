package com.eumeter.euclock.core

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * THE METRONOME'S ARITHMETIC (plain, tested; Jim, 2026-11-23: "a ticking
 * clock … audible intervals as you like, like metronome").
 *
 * The time between two ticks is kept in MICROSECONDS, so that both ways of
 * saying it are exact enough: beats a minute (130 a minute is 461 538 µs) and
 * a plain number of seconds (one tick every 5 s, every minute).
 *
 * IT CANNOT DRIFT: tick number n starts at sound frame
 * `n × interval × rate / 1 000 000`, worked out from n each time, never by
 * adding one interval to the last. The ticks are written into the sound
 * stream at those frames ([TickStream]), so the sound card's own clock keeps
 * the beat; no timer or delay is involved anywhere.
 */
object Beat {
    /** The fastest: 300 a minute. */
    const val MIN_MICROS = 200_000L
    /** The slowest: one tick an hour. */
    const val MAX_MICROS = 3_600_000_000L
    const val DEFAULT_MICROS = 500_000L
    /** Frames a second, on the phone and the desktop alike. */
    const val RATE = 48_000

    fun inRange(micros: Long) = micros in MIN_MICROS..MAX_MICROS

    /** The interval for [bpm] beats a minute; null when it isn't a number in range. */
    fun fromBpm(bpm: Double): Long? =
        if (bpm.isFinite() && bpm > 0) (60_000_000.0 / bpm).roundToLong().takeIf { inRange(it) } else null

    /** The interval for one tick every [seconds]; null when out of range. */
    fun fromSeconds(seconds: Double): Long? =
        if (seconds.isFinite() && seconds > 0) (seconds * 1_000_000.0).roundToLong().takeIf { inRange(it) } else null

    fun bpm(micros: Long): Double = 60_000_000.0 / micros
    fun seconds(micros: Long): Double = micros / 1_000_000.0

    /** A typed "beats a minute": "120", "92,5". */
    fun parseBpm(text: String): Long? = text.trim().replace(',', '.').toDoubleOrNull()?.let { fromBpm(it) }

    /** A typed time between ticks: seconds ("5", "0.5"), or "m:ss" / "h:mm:ss" ("1:00"). */
    fun parseSeconds(text: String): Long? {
        val t = text.trim().replace(',', '.')
        if (':' in t) return TimeText.parseLength(t)?.let { fromSeconds(it.toDouble()) }
        return t.toDoubleOrNull()?.let { fromSeconds(it) }
    }

    /** A number as it is typed back: whole when it is whole, else up to [places] decimals, no trailing zeros. */
    private fun number(v: Double, places: Int): String {
        val s = String.format(java.util.Locale.ROOT, "%.${places}f", v)
        return if ('.' in s) s.trimEnd('0').trimEnd('.') else s
    }

    fun bpmText(micros: Long): String = number(bpm(micros), 2)
    fun secondsText(micros: Long): String = number(seconds(micros), 3)

    /**
     * What the page reads large, and the words under it: beats a minute while
     * the ticks are close together, the time between them once they are two
     * seconds or more apart ("5 s", "1 min").
     */
    fun readout(micros: Long): Pair<String, String> =
        if (micros < 2_000_000L) number(bpm(micros), 1) to "beats a minute"
        else {
            val s = seconds(micros)
            val whole = s.toLong()
            val big = when {
                s != whole.toDouble() -> number(s, 2) + " s"
                whole >= 60 && whole % 60 == 0L -> "${whole / 60} min"
                whole >= 60 -> "${whole / 60} min ${whole % 60} s"
                else -> "$whole s"
            }
            big to "between ticks"
        }

    /** One beat a minute up or down from [micros] (the − and + beside the number), kept in range. */
    fun step(micros: Long, by: Int): Long {
        val next = (Math.round(bpm(micros)) + by).coerceAtLeast(1L)
        return (60_000_000.0 / next).roundToLong().coerceIn(MIN_MICROS, MAX_MICROS)
    }

    /**
     * The frame at which tick [n] starts, counted from tick 0, at [rate]
     * frames a second. From n each time: the error is under one frame for
     * every n, however long it has run (the product stays inside a Long for
     * years at any interval allowed here).
     */
    fun frameOf(n: Long, micros: Long, rate: Int = RATE): Long = n * micros * rate / 1_000_000L

    /** The slider (0..1) as the loudness the samples are multiplied by: squared, so the middle sounds like half. */
    fun gain(volume: Float): Float = volume.coerceIn(0f, 1f).let { it * it }

    /** How long one tick sounds, in milliseconds. */
    const val TICK_MS = 60

    /**
     * ONE TICK, made here (no sound file), BUILT TO BE HEARD OVER MUSIC
     * (Jim, 2026-12-06: "on max it's drowned out by music at any volume").
     * A sample cannot go past full scale, so the loudness comes from what
     * fills it: three tones where the ear is keenest (2, 3 and 4 kHz, not the
     * old lone 1.2 kHz), pushed hard into a soft limit so the first hundredths
     * of a second sit at full scale (a woodblock's crack, not a pip), dying
     * away over 60 ms instead of 30. About thirty times the energy of the old
     * tick at the same slider. It starts from nothing and ends at exactly
     * nothing, so it never clicks off. Samples in -1..1.
     */
    fun tick(rate: Int = RATE): FloatArray {
        val n = rate * TICK_MS / 1000
        val attack = rate / 4000          // a quarter of a millisecond in
        val tail = rate * 5 / 1000        // the last 5 ms down to zero
        val top = Math.tanh(DRIVE)
        return FloatArray(n) { i ->
            val t = i.toDouble() / rate
            val env = exp(-t / 0.014) * (if (i < attack) i.toDouble() / attack else 1.0) * (if (i >= n - tail) (n - 1 - i).toDouble() / tail else 1.0)
            val x = sin(2 * PI * 2000.0 * t) + 0.7 * sin(2 * PI * 3000.0 * t) + 0.5 * sin(2 * PI * 4000.0 * t)
            (0.98 * Math.tanh(DRIVE * env * x) / top).toFloat()
        }
    }
    private const val DRIVE = 5.0
}

/** The metronome as its page shows it. Nothing of it is ever written to a record; the last interval and volume are this device's settings. */
data class MetronomeState(
    val running: Boolean = false, val micros: Long = Beat.DEFAULT_MICROS, val volume: Float = 0.7f, val problem: String? = null,
    /** "Lower other sound while it ticks": off unless the person switched it on (phone only). */
    val quieten: Boolean = false,
)

/**
 * THE TICKS AS SOUND: the device's player asks [fill] for the next stretch of
 * samples (16-bit, one channel) again and again, and writes them to its
 * output. Silence between ticks is written too, so the count of frames
 * written IS the clock, and every tick lands on its frame ([Beat.frameOf]).
 *
 * The interval can change while it runs: the beat carries on from the last
 * tick heard (the next comes one new interval after it, or at once when that
 * moment has already gone by). The volume changes from the next sample.
 */
class TickStream(val rate: Int = Beat.RATE, micros: Long = Beat.DEFAULT_MICROS, volume: Float = 1f) {
    private val tick = Beat.tick(rate)
    @Volatile private var gain = Beat.gain(volume)
    private var micros = micros
    /** The next frame to be written. */
    private var frame = 0L
    /** Tick k of the present run of ticks starts at anchor + frameOf(k). */
    private var anchor = 0L
    private var n = 0L
    private var next = 0L
    private var lastStart = -1L
    /** Where in the tick's samples the sound is; -1 between ticks. */
    private var pos = -1
    /** How many ticks have started. */
    @get:Synchronized var beats = 0L
        private set

    fun setVolume(volume: Float) { gain = Beat.gain(volume) }

    @Synchronized fun setInterval(m: Long) {
        if (m == micros || !Beat.inRange(m)) return
        micros = m
        if (lastStart < 0) return                       // nothing heard yet: tick 0 is still to come, where it was
        anchor = lastStart; n = 1
        next = anchor + Beat.frameOf(1, micros, rate)
        if (next < frame) { anchor = frame - Beat.frameOf(1, micros, rate); next = frame }
    }

    /** Writes the next [len] samples into [out] (from index 0). */
    @Synchronized fun fill(out: ShortArray, len: Int = out.size) {
        val g = gain
        for (i in 0 until len) {
            if (frame >= next) {
                pos = 0; lastStart = frame; beats++
                n++; next = anchor + Beat.frameOf(n, micros, rate)
            }
            out[i] = if (pos >= 0) {
                val v = (tick[pos] * g * Short.MAX_VALUE).toInt().toShort()
                if (++pos >= tick.size) pos = -1
                v
            } else 0
            frame++
        }
    }
}
