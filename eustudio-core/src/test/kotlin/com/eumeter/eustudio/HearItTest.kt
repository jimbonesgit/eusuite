package com.eumeter.eustudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Hear it" (Jim, 2026-12-20: "year it button doesn't work"): a note let go before any of it was rendered must still be heard. */
class HearItTest {
    private val rate = 44100
    private fun engine(p: Project) = Engine(rate).also { it.setScore(Score.build(p, null, rate)) }

    /** What the button did until 2026-12-20: note on and note off in the same instant. */
    @Test fun aNotePressedAndLetGoAtOnceIsHeard() {
        val p = Grooves.project(Grooves.feel("bright")!!, "T")
        for (t in listOf(1, 2, 3)) {
            val e = engine(p)
            val buf = FloatArray(512)
            e.render(buf, 256)
            e.noteOn(t, 60); e.noteOff(t, 60)
            var peak = 0f
            repeat(60) { e.render(buf, 256); for (v in buf) peak = maxOf(peak, Math.abs(v)) }
            assertTrue("${p.tracks[t].name} was silent", peak > 0.01f)
            // and it does not go on sounding
            repeat(200) { e.render(buf, 256) }
            assertTrue(buf.all { Math.abs(it) < 1e-4f })
        }
    }

    private val band = Grooves.project(Grooves.feel("bright")!!, "T")
    private fun peak(x: FloatArray) = x.maxOfOrNull { Math.abs(it) } ?: 0f

    @Test fun everySoundIsHeardByItselfWhateverTheMixSays() {
        for (t in band.tracks) assertTrue(t.name, peak(Hearing.sound(band, t.id, null, rate).samples) > 0.05f)
        // muted, turned right down, silenced by another's Solo: the sound itself is still heard
        val hidden = band.copy(masterGain = 0.0, tracks = band.tracks.map { if (it.id == "bass") it.copy(mute = true, gain = 0.0) else it.copy(solo = it.id == "drums") })
        val h = Hearing.sound(hidden, "bass", null, rate)
        assertTrue(peak(h.samples) > 0.05f); assertNull(h.why)
    }

    @Test fun whenThereIsNothingToHearItSaysWhy() {
        val lead = band.instruments.getValue("lead") as WaveInstrument
        fun with(i: Instrument) = band.copy(instruments = band.instruments + (i.id to i))
        assertTrue(Hearing.sound(with(lead.copy(gain = 0.0)), "tune", null, rate).why!!.contains("level is at zero"))
        assertTrue(Hearing.sound(with(lead.copy(wave = List(64) { 0.0 })), "tune", null, rate).why!!.contains("flat line"))
        assertTrue(Hearing.sound(Project(), "x", null, rate).why!!.contains("Add a track"))
        assertTrue(Hearing.sound(band.copy(tracks = band.tracks + Track("r", "Voice", "")), "r", null, rate).why!!.contains("plays recordings"))
        assertTrue(Hearing.sound(with(SamplerInstrument("lead", "Take", "samples/no.wav")), "tune", null, rate).why!!.contains("missing"))
    }

    @Test fun playSaysWhyItWouldBeSilent() {
        assertNull(Hearing.why(band))
        assertTrue(Hearing.why(Project())!!.nothing)
        assertTrue(Hearing.why(Starter.project("E"))!!.let { it.nothing && it.say.contains("no block has notes") })
        val muted = Hearing.why(band.copy(tracks = band.tracks.map { it.copy(mute = true) }))!!
        assertTrue(muted.say, !muted.nothing && muted.say.contains("muted"))
        assertTrue(Hearing.why(band.copy(tracks = band.tracks.map { it.copy(solo = it.id == "tune") }))!!.say.contains("Solo"))
        assertTrue(Hearing.why(band.copy(masterGain = 0.0))!!.say.contains("whole mix"))
        assertTrue(Hearing.why(band.copy(loop = LoopRange(40.0, 48.0)), looping = true)!!.say.contains("that loops"))
        assertNull(Hearing.why(band.copy(loop = LoopRange(20.0, 24.0)), looping = true))
        assertEquals(32.0, Hearing.lastSound(band), 0.0)
        assertEquals(0.0, Hearing.lastSound(Starter.project("E")), 0.0)
    }

    @Test fun aFeelIsHeardBeforeItIsChosen() {
        val x = Hearing.start(band, null, rate, 16.0)
        assertTrue(peak(x) > 0.05f)
        // four bars at 110, and the last notes dying away
        assertTrue("${x.size / rate.toDouble()}", x.size / rate.toDouble() in 8.5..11.0)
    }

    @Test fun aDeletedPieceComesBack() {
        val home = TestKit.tempDir()
        val dir = java.io.File(home, "one").also { ProjectFiles.write(it, band) }
        val aside = Library.putAside(dir)!!
        assertTrue(Library.list(home).isEmpty())
        java.io.File(home, "one").mkdir()
        assertEquals("one-2", Library.bringBack(aside)!!.name)
        assertEquals(1, Library.list(home).size)
        Library.putAside(java.io.File(home, "one-2")); Library.clearAside(home)
        assertEquals(listOf("one"), home.list()!!.toList())
        home.deleteRecursively()
    }
}
