package com.eumeter.eustudio

import java.io.File
import java.nio.file.Files

/** What the tests share: small projects, and ways of asking a rendered sound what is in it. */
object TestKit {
    const val SR = 44100

    fun tempDir(): File = Files.createTempDirectory("eustudio-test").toFile().also { it.deleteOnExit() }

    fun sine(points: Int = 256): List<Double> = List(points) { Math.sin(2.0 * Math.PI * it / points) }
    fun square(points: Int = 256): List<Double> = List(points) { if (it < points / 2) 0.8 else -0.8 }

    /** One track playing [notes] with a plain instrument made of [wave]: quick to start and stop, held at full level. */
    fun one(
        notes: List<Note>, wave: List<Double> = sine(), tempo: Double = 120.0, length: Double = 4.0,
        envelope: Envelope = Envelope(attack = 0.002, decay = 0.0, sustain = 1.0, release = 0.005),
        instrument: (WaveInstrument) -> Instrument = { it }, track: (Track) -> Track = { it },
    ): Project {
        val inst = instrument(WaveInstrument("w", "W", wave, envelope, gain = 0.5))
        return Project(
            name = "t", tempo = tempo, masterGain = 1.0,
            tracks = listOf(track(Track("a", "A", "w"))),
            arrangement = listOf(Placement("a", "p", 0.0)),
            instruments = mapOf("w" to inst), patterns = mapOf("p" to Pattern("p", "P", length, notes)),
        )
    }

    fun left(r: Rendered): FloatArray = FloatArray(r.frames) { r.samples[it * 2] }
    fun right(r: Rendered): FloatArray = FloatArray(r.frames) { r.samples[it * 2 + 1] }

    /** How strongly [hz] is present in [x] between two times: the amplitude of a sine of that pitch. */
    fun strength(x: FloatArray, hz: Double, from: Double, to: Double, sr: Int = SR): Double {
        val a = (from * sr).toInt(); val b = minOf(x.size, (to * sr).toInt())
        var re = 0.0; var im = 0.0
        for (i in a until b) {
            // a soft window, so a pitch between two measured ones does not smear across both
            val w = 0.5 - 0.5 * Math.cos(2.0 * Math.PI * (i - a) / (b - a))
            val ph = 2.0 * Math.PI * hz * i / sr
            re += x[i] * w * Math.cos(ph); im += x[i] * w * Math.sin(ph)
        }
        return 4.0 * Math.sqrt(re * re + im * im) / (b - a)
    }

    /** The pitch of [x] between two times, by counting how often it rises through zero. */
    fun pitchByCrossings(x: FloatArray, from: Double, to: Double, sr: Int = SR): Double {
        val a = (from * sr).toInt(); val b = minOf(x.size - 1, (to * sr).toInt())
        var first = -1.0; var last = -1.0; var n = 0
        for (i in a until b) if (x[i] <= 0f && x[i + 1] > 0f) {
            val t = i + (-x[i] / (x[i + 1] - x[i])).toDouble()
            if (first < 0) first = t else n++
            last = t
        }
        return if (n == 0) 0.0 else n * sr / (last - first)
    }

    fun peak(x: FloatArray, from: Double, to: Double, sr: Int = SR): Float {
        var m = 0f
        for (i in (from * sr).toInt() until minOf(x.size, (to * sr).toInt())) m = maxOf(m, Math.abs(x[i]))
        return m
    }

    /** A sung line: each (pitch, seconds) with [gap] seconds of quiet after it; a voice-like tone with a little wobble and breath. */
    fun hum(notes: List<Pair<Double, Double>>, gap: Double = 0.06, lead: Double = 0.2, sr: Int = SR, seed: Long = 7): FloatArray {
        val total = lead + notes.sumOf { it.second + gap } + 0.3
        val out = FloatArray((total * sr).toInt())
        val rnd = java.util.Random(seed)
        var t0 = lead
        var phase = 0.0
        for ((pitch, secs) in notes) {
            val n = (secs * sr).toInt()
            val at = (t0 * sr).toInt()
            for (i in 0 until n) {
                val t = i.toDouble() / sr
                val vib = 0.15 * Math.sin(2.0 * Math.PI * 5.5 * t)
                phase += Pitch.hz(pitch + vib) / sr
                val env = minOf(1.0, t / 0.03, (secs - t) / 0.03)
                val x = 2.0 * Math.PI * phase
                out[at + i] = (env * 0.3 * (Math.sin(x) + 0.5 * Math.sin(2 * x) + 0.25 * Math.sin(3 * x) + 0.1 * Math.sin(5 * x))).toFloat()
            }
            t0 += secs + gap
        }
        for (i in out.indices) out[i] += (rnd.nextGaussian() * 0.003).toFloat()
        return out
    }
}
