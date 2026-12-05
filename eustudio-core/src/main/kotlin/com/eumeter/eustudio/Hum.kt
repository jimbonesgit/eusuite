package com.eumeter.eustudio

/** One sung note as it was heard: seconds from the start of the take, and a pitch that need not be in tune (60.3). */
data class SungNote(val start: Double, val length: Double, val pitch: Double)

/** A take turned into notes: [notes] on the grid, ready for a pattern; [heard] what was really sung, in beats, kept beside them. */
class Heard(val notes: List<Note>, val heard: List<HeardNote>, val length: Double)

/**
 * HUM TO NOTES. A person sings or hums one line; this finds where each note
 * starts and ends and what pitch it is. Plain arithmetic on the recording,
 * nothing learned and nothing sent anywhere.
 *
 * The pitch of each short slice is found by the YIN method (de Cheveigné and
 * Kawahara, 2002): the slice is compared with itself moved along by every
 * candidate period, and the first period at which the two nearly agree is
 * the pitch. Slices too quiet, or agreeing with themselves at no period
 * (breath, consonants), have no pitch. Runs of slices of nearly one pitch
 * are notes.
 */
object Hum {
    /** A voice, low to high, with room either side. */
    const val MIN_HZ = 65.0
    const val MAX_HZ = 1100.0
    private const val AGREE = 0.15
    /** A note shorter than this is a slide between notes or a stumble. */
    private const val MIN_NOTE_SECONDS = 0.07
    /** Slices further than this from the note so far (in semitones) begin another note. */
    private const val SAME_NOTE = 0.8

    /** The pitch of every slice as a MIDI number, NaN where there is none; one slice every [hop] samples. */
    fun track(samples: FloatArray, sampleRate: Int, hop: Int = hopFor(sampleRate)): DoubleArray {
        val maxTau = (sampleRate / MIN_HZ).toInt()
        val minTau = maxOf(2, (sampleRate / MAX_HZ).toInt())
        val window = maxTau * 2
        val count = if (samples.size < window + maxTau) 0 else (samples.size - window - maxTau) / hop + 1
        val out = DoubleArray(count) { Double.NaN }
        if (count == 0) return out
        // how loud is "singing" in this take: slices far below its loud parts are silence between notes
        val rms = DoubleArray(count)
        for (f in 0 until count) {
            var s = 0.0
            val at = f * hop
            for (i in 0 until window) s += samples[at + i] * samples[at + i]
            rms[f] = Math.sqrt(s / window)
        }
        val loud = rms.sortedArray()[(count * 0.9).toInt().coerceAtMost(count - 1)]
        val gate = maxOf(0.004, loud * 0.12)
        val d = DoubleArray(maxTau + 1)
        for (f in 0 until count) {
            if (rms[f] < gate) continue
            val at = f * hop
            for (tau in 1..maxTau) {
                var s = 0.0
                for (i in 0 until window) { val x = samples[at + i] - samples[at + i + tau]; s += x * x }
                d[tau] = s
            }
            // each difference against the mean of those before it, so that "small" means small for this slice
            var run = 0.0
            d[0] = 1.0
            for (tau in 1..maxTau) { run += d[tau]; d[tau] = if (run > 0) d[tau] * tau / run else 1.0 }
            var tau = minTau
            var found = -1
            while (tau < maxTau) {
                if (d[tau] < AGREE) {
                    while (tau + 1 < maxTau && d[tau + 1] < d[tau]) tau++
                    found = tau
                    break
                }
                tau++
            }
            if (found < 0) continue
            // between the two neighbours, where the dip really is
            val a = d[found - 1]; val b = d[found]; val c = d[found + 1]
            val shift = if (found > 1 && found < maxTau && a - 2 * b + c != 0.0) 0.5 * (a - c) / (a - 2 * b + c) else 0.0
            out[f] = Pitch.ofHz(sampleRate / (found + shift.coerceIn(-1.0, 1.0)))
        }
        return out
    }

    /** About a hundredth of a second. */
    fun hopFor(sampleRate: Int): Int = maxOf(64, sampleRate / 100)

    /** The notes of a take, as they were sung. */
    fun notes(samples: FloatArray, sampleRate: Int): List<SungNote> {
        val hop = hopFor(sampleRate)
        val pitch = track(samples, sampleRate, hop)
        val secs = hop.toDouble() / sampleRate
        // a slice's time is the middle of what it looked at
        val lead = (sampleRate / MIN_HZ).toInt().toDouble() / sampleRate
        val out = ArrayList<SungNote>()
        val run = ArrayList<Double>()
        var from = 0
        var gap = 0
        var odd = 0
        fun close(upTo: Int) {
            if (run.isNotEmpty() && (upTo - from) * secs >= MIN_NOTE_SECONDS) {
                val sorted = run.sorted()
                out += SungNote(from * secs + lead, (upTo - from) * secs, sorted[sorted.size / 2])
            }
            run.clear(); gap = 0; odd = 0
        }
        fun middle(): Double { val s = run.sorted(); return s[s.size / 2] }
        for (f in pitch.indices) {
            val p = pitch[f]
            if (p.isNaN()) {
                // one or two lost slices inside a note are a crack in the voice, not its end
                if (run.isNotEmpty() && ++gap >= 3) close(f - gap + 1)
                continue
            }
            if (run.isEmpty()) { from = f; run += p; gap = 0; odd = 0; continue }
            if (Math.abs(p - middle()) <= SAME_NOTE) { run += p; gap = 0; odd = 0; continue }
            // away from the note: two slices running that agree with each other are a new note, one alone is a wobble
            odd++
            if (odd >= 2 && Math.abs(p - pitch[f - 1]) <= SAME_NOTE) {
                close(f - 1)
                from = f - 1; run += pitch[f - 1]; run += p
            }
        }
        close(pitch.size - gap)
        return out
    }

    /**
     * Sung notes set on a grid of [grid] beats at [tempo]. With [fromFirst] the
     * first note starts the pattern (a person hums without a count-in); without,
     * the take's own start does. Starts and ends go to the nearest grid line, a
     * note is never shorter than one step, pitches go to the nearest semitone,
     * and since one voice sang, a note ends where the next begins. The pattern's
     * length is whole bars of [barBeats].
     */
    fun toPattern(sung: List<SungNote>, tempo: Double, grid: Double, barBeats: Double = 4.0, fromFirst: Boolean = true, velocity: Double = 0.8): Heard {
        if (sung.isEmpty()) return Heard(emptyList(), emptyList(), barBeats)
        val beat = tempo / 60.0
        val zero = if (fromFirst) sung.first().start else 0.0
        val heard = sung.map { HeardNote(r3((it.start - zero) * beat), r3(it.length * beat), r3(it.pitch)) }
        val notes = ArrayList<Note>()
        for (h in heard) {
            val start = Math.round(h.start / grid) * grid
            val end = maxOf(start + grid, Math.round((h.start + h.length) / grid) * grid)
            val last = notes.lastOrNull()
            if (last != null && start < last.start + last.length) {
                // the grid pulled two notes onto one line: the earlier one gives way, or the later moves a step on
                if (start > last.start) notes[notes.size - 1] = last.copy(length = start - last.start)
                else { notes += Note(last.start + last.length, maxOf(grid, end - last.start - last.length), Math.round(h.pitch).toInt().coerceIn(0, 127), velocity); continue }
            }
            notes += Note(start, end - start, Math.round(h.pitch).toInt().coerceIn(0, 127), velocity)
        }
        val endBeat = notes.maxOf { it.start + it.length }
        return Heard(notes, heard, maxOf(1.0, Math.ceil(endBeat / barBeats - 1e-9)) * barBeats)
    }

    private fun r3(d: Double) = Math.round(d * 1000.0) / 1000.0
}
