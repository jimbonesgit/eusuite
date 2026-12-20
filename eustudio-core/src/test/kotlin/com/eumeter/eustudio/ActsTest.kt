package com.eumeter.eustudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Undo and redo of every kind of change, and beside changes that came from outside. */
class ActsTest {
    private val start = Grooves.project(Grooves.feel("bright")!!, "Piece")
    private fun Project.with(id: String, change: (Pattern) -> Pattern) = copy(patterns = patterns + (id to change(patterns.getValue(id))))
    private fun Project.withTrack(id: String, change: (Track) -> Track) = copy(tracks = tracks.map { if (it.id == id) change(it) else it })

    @Test fun `undo steps back, redo steps forward again, and a new act ends what could be redone`() {
        val h = ActHistory(3)
        assertFalse(h.canUndo); assertFalse(h.canRedo); assertNull(h.undo()); assertNull(h.redo())
        val acts = (1..5).map { Act(start, start.copy(tempo = 100.0 + it)) }
        acts.forEach(h::did)
        // no more than the limit is kept
        assertEquals(listOf(acts[4], acts[3], acts[2], null), List(4) { h.undo() })
        assertEquals(acts[2], h.redo()); assertTrue(h.canRedo)
        h.did(acts[0]); assertFalse(h.canRedo); assertEquals(acts[0], h.undo())
    }

    /** Every kind of change there is: there, back, and there again, to exactly what it was. */
    @Test fun `every kind of change goes back and forth exactly`() {
        val changes: Map<String, (Project) -> Project> = linkedMapOf(
            "a note" to { p -> p.with("tune") { it.copy(notes = it.notes + Note(0.0, 1.0, 64)) } },
            "a track" to { p -> Grooves.add(p, Grooves.Part.TUNE, null).project },
            "track removed" to { p -> p.copy(tracks = p.tracks.filter { it.id != "bass" }, arrangement = p.arrangement.filter { it.track != "bass" }) },
            "level" to { p -> p.withTrack("bass") { it.copy(gain = 0.3) } }, "pan" to { p -> p.withTrack("bass") { it.copy(pan = -0.5) } },
            "mute" to { p -> p.withTrack("bass") { it.copy(mute = true) } }, "solo" to { p -> p.withTrack("bass") { it.copy(solo = true) } },
            "effects" to { p -> p.withTrack("bass") { it.copy(effects = listOf(ReverbEffect())) } },
            "mix" to { p -> p.copy(masterGain = 0.4, masterEffects = listOf(LimiterEffect())) },
            "sound" to { p -> p.copy(instruments = p.instruments + ("lead" to (p.instruments.getValue("lead") as WaveInstrument).copy(wave = TestKit.square(64)))) },
            "loop" to { p -> p.copy(loop = LoopRange(0.0, 8.0)) }, "tempo" to { p -> p.copy(tempo = 91.0) }, "key" to { p -> p.copy(key = "D minor") }, "name" to { p -> p.copy(name = "N") },
            "time signature" to { p -> p.copy(beatsPerBar = 3) },
            "a block moved" to { p -> p.copy(arrangement = p.arrangement.map { if (it.track == "tune") it.copy(at = 8.0) else it }) },
            "a block deleted" to { p -> Removal.pattern(p, "beat") }, "a sound deleted" to { p -> Removal.instrument(p, "pad") },
            "a take" to { p -> p.copy(tracks = p.tracks + Track("rec", "Recording", ""), clips = listOf(Clip("rec", "samples/take-1.wav", 0.0, 0.0, 2.0))) },
        )
        for ((name, change) in changes) {
            val after = change(start)
            assertTrue(name, after != start)
            val back = Acts.apply(after, start, after)
            assertEquals(name, start, back.project); assertEquals(name, emptyList<String>(), back.kept)
            assertEquals(name, after, Acts.apply(start, after, start).project)
            // and beside something from outside that has nothing to do with it: that stays, through undo and redo
            fun outside(p: Project) = p.copy(extra = p.extra + ("why" to "the hook"), patterns = p.patterns + ("helpers" to Pattern("helpers", "Helper's", 4.0, listOf(Note(0.0, 1.0, 50)))))
            val undone = Acts.apply(after, start, outside(after))
            assertEquals(name, outside(start), undone.project); assertEquals(name, emptyList<String>(), undone.kept)
            assertEquals(name, outside(after), Acts.apply(start, after, undone.project).project)
        }
    }

    @Test fun `undo takes back one's own note out of a block a helper has added to`() {
        val mine = start.with("tune") { it.copy(notes = listOf(Note(0.0, 1.0, 64))) }
        val theirs = Note(2.0, 1.0, 67)
        val now = mine.with("tune") { it.copy(notes = it.notes + theirs) }
        val r = Acts.apply(mine, start, now)
        assertEquals(listOf(theirs), r.project.patterns.getValue("tune").notes)
        assertEquals(emptyList<String>(), r.kept)
    }

    @Test fun `what was changed from outside since is left as it is and named`() {
        val mine = start.copy(tempo = 90.0).withTrack("bass") { it.copy(gain = 0.5) }
        // the helper set the tempo again, and turned the drums down
        val now = mine.copy(tempo = 84.0).withTrack("drums") { it.copy(gain = 0.7) }
        val r = Acts.apply(mine, start, now)
        assertEquals(84.0, r.project.tempo, 0.0)
        assertEquals(1.0, r.project.track("bass")!!.gain, 0.0)
        assertEquals(0.7, r.project.track("drums")!!.gain, 0.0)
        assertEquals(listOf("the tempo"), r.kept)
        // a note rewritten from outside is not doubled by taking back the move of it
        val moved = start.with("tune") { it.copy(notes = listOf(Note(1.0, 1.0, 64))) }
        val before = start.with("tune") { it.copy(notes = listOf(Note(0.0, 1.0, 64))) }
        val rewritten = start.with("tune") { it.copy(notes = listOf(Note(2.0, 1.0, 70))) }
        val k = Acts.apply(moved, before, rewritten)
        assertEquals(rewritten, k.project); assertEquals(listOf("block Your tune"), k.kept)
    }

    @Test fun `a track something from outside now stands on is not taken from under it`() {
        val added = Grooves.add(start, Grooves.Part.TUNE, null)
        val now = added.project.copy(arrangement = added.project.arrangement + Placement(added.track, "chords", 32.0))
        val r = Acts.apply(added.project, start, now)
        assertTrue(r.project.tracks.any { it.id == added.track })
        assertTrue(r.project.arrangement.any { it.track == added.track && it.pattern == "chords" })
        assertTrue(r.project.instruments.containsKey(r.project.track(added.track)!!.instrument))
        assertTrue(r.kept.any { it.startsWith("track ") })
    }

    @Test fun `a part is added in the piece's key and as long as it is`() {
        val empty = Starter.project("E")
        val beat = Grooves.add(empty, Grooves.Part.BEAT, Grooves.feel("driving"))
        // the empty drum track of a piece started empty is filled, not doubled
        assertEquals(listOf("Melody", "Drums"), beat.project.tracks.map { it.name }); assertEquals("drums", beat.track)
        assertEquals(124.0, beat.project.tempo, 0.0)
        val chords = Grooves.add(beat.project.copy(key = "C minor"), Grooves.Part.CHORDS, Grooves.feel("laidback"))
        assertEquals(124.0, chords.project.tempo, 0.0)
        assertTrue(chords.project.patterns.getValue(chords.pattern).notes.all { Scale.of("C minor")!!.has(it.pitch) })
        assertEquals("laidback", Grooves.goesWith(chords.project)!!.id)
        assertEquals("laidback", Grooves.offered(chords.project, Grooves.Part.BASS).first().id)
        assertTrue(Grooves.offered(chords.project, Grooves.Part.BASS).all { it.minor })
        assertEquals(32.0, chords.project.lengthOf(chords.project.arrangement.last()), 0.0)
        val bass = Grooves.add(chords.project, Grooves.Part.BASS, null)
        assertTrue(bass.project.patterns.getValue(bass.pattern).notes.isEmpty())
        assertTrue(Render.project(chords.project, null).peak > 0.05f)
    }
}
