package com.eumeter.eustudio

/**
 * TAP TO RHYTHM. A person taps a rhythm (on the desk by the microphone, or on
 * a key); this finds when each tap fell, guesses the tempo they were keeping,
 * and sets the taps on a grid as a pattern.
 */
object Tap {

    /**
     * When each tap, clap or other sudden sound begins in a recording, in
     * seconds. A tap is a moment at which the loudness leaps (several times
     * over what it was a moment before) from something clearly above the
     * take's quiet; taps closer than [apart] seconds are one.
     */
    fun onsets(samples: FloatArray, sampleRate: Int, apart: Double = 0.07): List<Double> {
        val hop = maxOf(16, sampleRate / 400)
        val count = samples.size / hop
        if (count < 4) return emptyList()
        val e = DoubleArray(count)
        for (f in 0 until count) {
            var s = 0.0
            for (i in 0 until hop) { val x = samples[f * hop + i]; s += x * x }
            e[f] = Math.sqrt(s / hop)
        }
        val loud = e.sortedArray()[(count * 0.98).toInt().coerceAtMost(count - 1)]
        val floor = maxOf(0.01, loud * 0.2)
        val out = ArrayList<Double>()
        var f = 1
        while (f < count) {
            // against the loudest of the last few slices, so a tap's own ringing does not count as another
            var before = 1e-4
            for (k in maxOf(0, f - 4) until f) before = maxOf(before, e[k])
            if (e[f] > floor && e[f] > before * 2.5) {
                val t = f * hop.toDouble() / sampleRate
                if (out.isEmpty() || t - out.last() >= apart) out += t
                // step past the tap's body
                f += maxOf(1, (apart * sampleRate / hop).toInt() / 2)
            } else f++
        }
        return out
    }

    /**
     * The tempo a person was keeping, from when their taps fell, or null from
     * fewer than three. The commonest gap between taps is taken as a beat or a
     * simple part of one (whichever puts the tempo between 70 and 160), then
     * made exact by laying a steady grid through every tap.
     */
    fun tempo(times: List<Double>): Double? {
        if (times.size < 3) return null
        val gaps = (1 until times.size).map { times[it] - times[it - 1] }.filter { it > 0.03 }.sorted()
        if (gaps.isEmpty()) return null
        var beat = gaps[gaps.size / 2]
        while (60.0 / beat > 160.0) beat *= 2
        while (60.0 / beat < 70.0) beat /= 2
        // every tap sits on some quarter of a beat: the best straight line through (which quarter, when) gives the beat
        val step = beat / 4
        var sk = 0.0; var st = 0.0; var skk = 0.0; var skt = 0.0
        var k = 0.0
        for ((n, t) in times.withIndex()) {
            // counted on from the tap before, gap by gap: a first guess a little off never adds up to a whole quarter
            if (n > 0) k += Math.round((t - times[n - 1]) / step).toDouble()
            sk += k; st += t; skk += k * k; skt += k * t
        }
        val n = times.size
        val den = n * skk - sk * sk
        val exact = if (den > 0) (n * skt - sk * st) / den * 4 else beat
        // the line is trusted only if it stayed near the first guess
        val use = if (exact > beat * 0.9 && exact < beat * 1.1) exact else beat
        return 60.0 / use
    }

    /**
     * Taps as a pattern at [tempo] on a grid of [grid] beats, the first tap on
     * the first beat. Every note is [pitch], one step long; two taps on one
     * line are one note. What was tapped is kept as [Heard.heard].
     */
    fun toPattern(times: List<Double>, tempo: Double, grid: Double, pitch: Int, barBeats: Double = 4.0, velocity: Double = 0.9): Heard {
        if (times.isEmpty()) return Heard(emptyList(), emptyList(), barBeats)
        val beat = tempo / 60.0
        val t0 = times.first()
        val heard = times.map { HeardNote(Math.round((it - t0) * beat * 1000.0) / 1000.0, 0.0, pitch.toDouble()) }
        val starts = heard.map { Math.round(it.start / grid) * grid }.distinct()
        val notes = starts.map { Note(it, grid, pitch, velocity) }
        return Heard(notes, heard, maxOf(1.0, Math.ceil((starts.last() + grid) / barBeats - 1e-9)) * barBeats)
    }
}

/**
 * NOTES PLAYED IN TIME WITH THE TRANSPORT (a MIDI keyboard, the computer's
 * keys). The caller says when each key went down and came up, in beats; this
 * pairs them into notes. Nothing here knows about devices.
 */
class NoteTake {
    private class Down(val pitch: Int, val velocity: Double, val beat: Double)
    private val down = ArrayList<Down>()
    private val done = ArrayList<Note>()

    @Synchronized fun noteOn(pitch: Int, velocity: Double, beat: Double) {
        // the same key again before it came up: the first one ends here
        noteOff(pitch, beat)
        down += Down(pitch, velocity.coerceIn(0.0, 1.0), beat)
    }

    @Synchronized fun noteOff(pitch: Int, beat: Double) {
        val d = down.firstOrNull { it.pitch == pitch } ?: return
        down.remove(d)
        done += Note(d.beat, maxOf(0.01, beat - d.beat), d.pitch, d.velocity)
    }

    /** What has been played so far, keys still down drawn up to [beat]: to be watched while it records. */
    @Synchronized fun sofar(beat: Double): List<Note> =
        done + down.map { Note(it.beat, maxOf(0.01, beat - it.beat), it.pitch, it.velocity) }

    /** Every note played; keys still down end at [beat]. */
    @Synchronized fun finish(beat: Double): List<Note> {
        for (d in down.toList()) noteOff(d.pitch, beat)
        return done.sortedWith(compareBy({ it.start }, { it.pitch }))
    }

    companion object {
        /**
         * Played notes set on a grid of [grid] beats inside a pattern [length]
         * beats long that goes round: a start goes to the nearest line (one
         * that lands on the end goes to the beginning), a length to the
         * nearest step and never less than one.
         */
        fun onGrid(notes: List<Note>, grid: Double, length: Double): List<Note> = notes.map { n ->
            var start = Math.round(n.start / grid) * grid
            start = ((start % length) + length) % length
            n.copy(start = start, length = maxOf(grid, Math.round(n.length / grid) * grid))
        }
    }
}
