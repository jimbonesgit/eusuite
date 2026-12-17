package com.eumeter.eustudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Starting from a feel (Grooves) and the grid of tracks and blocks (Arrange). */
class StartersTest {
    @Test fun everyFeelIsAPlainPieceThatReadsBackAndSounds() {
        for (f in Grooves.FEELS) {
            val p = Grooves.project(f, "Try ${f.id}")
            val dir = TestKit.tempDir()
            ProjectFiles.write(dir, p)
            val back = ProjectFiles.read(dir)
            assertTrue("${f.id}: ${back.problems}", back.problems.isEmpty())
            assertEquals(f.tempo, back.project!!.tempo, 0.0)
            assertEquals(f.key, back.project!!.key)
            assertEquals(listOf("Drums", "Bass", "Chords", "Your tune"), back.project!!.tracks.map { it.name })
            // the person's tune is empty; the band plays eight bars
            assertTrue(back.project!!.patterns["tune"]!!.notes.isEmpty())
            assertEquals(32.0, back.project!!.endBeats, 1e-9)
            val r = Render.project(back.project!!, dir)
            assertTrue("${f.id} sounds", r.peak > 0.05f)
            assertTrue("${f.id} is not squashed by the ceiling: ${r.peak}", r.peak <= 1f)
            dir.deleteRecursively()
        }
    }

    @Test fun chordsAreTheKeysChordsAndSitRoundMiddleC() {
        val bright = Grooves.feel("bright")!!
        // C major, I V vi IV: C E G, G B D, A C E, F A C
        val pcs = (0 until 4).map { b -> Grooves.triad(bright, b).map { Math.floorMod(it, 12) } }
        assertEquals(listOf(listOf(0, 4, 7), listOf(7, 11, 2), listOf(9, 0, 4), listOf(5, 9, 0)), pcs)
        for (f in Grooves.FEELS) for (b in 0 until 4) {
            assertTrue(Grooves.triad(f, b).all { it in 53..76 })
            assertTrue(Grooves.bassNote(f, b) in 28..39)
            // the bass plays the chord's root
            assertEquals(Math.floorMod(Grooves.triad(f, b)[0], 12), Math.floorMod(Grooves.bassNote(f, b), 12))
        }
    }

    @Test fun aBlockRepeatedMakesRoomAfterIt() {
        val p = Grooves.project(Grooves.feel("warm")!!, "w").let { it.copy(arrangement = it.arrangement + Placement("tune", "tune", 16.0)) }
        val first = p.arrangement.first { it.track == "tune" && it.at == 0.0 }
        val q = Arrange.repeat(p, first)!!
        assertEquals(listOf(0.0, 16.0, 32.0), q.arrangement.filter { it.track == "tune" }.map { it.at }.sorted())
        // other tracks are not moved
        assertEquals(p.arrangement.filter { it.track != "tune" }, q.arrangement.filter { it.track != "tune" })
    }

    @Test fun drumsGoWhereDrumsPlayAndNotesWhereNotesDo() {
        val p = Grooves.project(Grooves.feel("driving")!!, "d").let { it.copy(tracks = it.tracks + Track("voice", "Voice", "")) }
        val beat = p.arrangement.first { it.track == "drums" }
        val bass = p.arrangement.first { it.track == "bass" }
        assertEquals(Arrange.Kind.DRUMS, Arrange.kindOf(p, "drums"))
        assertNotNull(Arrange.whyNot(p, beat, "bass"))
        assertNotNull(Arrange.whyNot(p, bass, "drums"))
        assertNotNull(Arrange.whyNot(p, bass, "voice"))
        assertNull(Arrange.whyNot(p, bass, "tune"))
    }

    @Test fun whatIsPlayedCanBeWatchedBeforeItEnds() {
        val t = NoteTake()
        t.noteOn(60, 0.8, 0.5)
        assertEquals(listOf(Note(0.5, 0.5, 60, 0.8)), t.sofar(1.0))
        t.noteOff(60, 1.5); t.noteOn(62, 0.7, 2.0)
        assertEquals(2, t.sofar(2.25).size)
        assertEquals(2, t.finish(3.0).size)
    }
}
