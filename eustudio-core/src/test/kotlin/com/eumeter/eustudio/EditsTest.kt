package com.eumeter.eustudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Undo and redo, edits to several notes at once, taking a piece out of the project, and listening back to a take. */
class EditsTest {
    private val a = Note(0.0, 1.0, 60)
    private val b = Note(1.0, 0.5, 64, 0.5)
    private val c = Note(2.0, 1.0, 67)
    private val all = listOf(a, b, c)
    private val pitches = (108 downTo 24).toList()

    @Test fun `undo steps back, redo steps forward again, and a new act ends what could be redone`() {
        val h = History<String>()
        assertFalse(h.canUndo); assertFalse(h.canRedo)
        assertNull(h.undo("one")); assertNull(h.redo("one"))
        h.did("one"); h.did("two")
        assertEquals("two", h.undo("three"))
        assertEquals("one", h.undo("two"))
        assertFalse(h.canUndo)
        assertEquals("two", h.redo("one"))
        assertEquals("three", h.redo("two"))
        assertFalse(h.canRedo)
        assertEquals("two", h.undo("three"))
        h.did("two")
        assertFalse("a new act leaves nothing to redo", h.canRedo)
        assertTrue(h.canUndo)
    }

    @Test fun `the history keeps no more than its limit`() {
        val h = History<Int>(3)
        for (k in 1..10) h.did(k)
        assertEquals(listOf(10, 9, 8, null), List(4) { h.undo(0) })
    }

    @Test fun `a rubber band holds the notes that sound inside it`() {
        assertEquals(setOf(a, b), NoteEdits.inBox(all, 0.5, 1.25, setOf(60, 64, 67)))
        // drawn from right to left, it is the same band
        assertEquals(setOf(a, b), NoteEdits.inBox(all, 1.25, 0.5, setOf(60, 64, 67)))
        assertEquals(setOf(b), NoteEdits.inBox(all, 0.0, 4.0, setOf(64)))
        // a note that ends exactly where the band begins is not in it
        assertEquals(emptySet<Note>(), NoteEdits.inBox(all, 1.0, 1.0, setOf(60)))
        assertEquals(setOf(a), NoteEdits.toggle(setOf(a, b), b))
        assertEquals(setOf(a, b), NoteEdits.toggle(setOf(a), b))
    }

    @Test fun `chosen notes move together and keep their places in the list`() {
        val e = NoteEdits.moved(all, setOf(a, c), 0.5, -2, pitches, 4.0, 0.25)
        assertEquals(listOf(Note(0.5, 1.0, 62), b, Note(2.5, 1.0, 69)), e.notes)
        assertEquals(setOf(Note(0.5, 1.0, 62), Note(2.5, 1.0, 69)), e.chosen)
    }

    @Test fun `a group stops as one at the pattern's edges`() {
        // two beats to the left is asked: the first note is at 0, so nothing moves
        assertEquals(all, NoteEdits.moved(all, setOf(a, c), -2.0, 0, pitches, 4.0, 0.25).notes)
        // far to the right: the last note stops on the pattern's last step and the first keeps its distance
        val e = NoteEdits.moved(all, setOf(a, c), 9.0, 0, pitches, 4.0, 0.25)
        assertEquals(listOf(1.75, 1.0, 3.75), e.notes.map { it.start })
        // far up: the highest note stops at the top row, the interval is kept
        val up = NoteEdits.moved(all, setOf(a, c), 0.0, -500, pitches, 4.0, 0.25)
        assertEquals(listOf(101, 64, 108), up.notes.map { it.pitch })
        // nothing chosen, nothing changes
        assertEquals(all, NoteEdits.moved(all, emptySet(), 1.0, 1, pitches, 4.0, 0.25).notes)
    }

    @Test fun `on a kit a row is a piece, not a semitone`() {
        val kit = listOf(49, 46, 42, 39, 38, 36)
        val notes = listOf(Note(0.0, 0.25, 36), Note(1.0, 0.25, 38), Note(2.0, 0.25, 61))
        val e = NoteEdits.moved(notes, notes.toSet(), 0.0, -2, kit, 4.0, 0.25)
        // 36 → 39, 38 → 42; the note on a pitch the kit has no piece for keeps it
        assertEquals(listOf(39, 42, 61), e.notes.map { it.pitch })
    }

    @Test fun `velocity is set on the chosen notes only`() {
        val e = NoteEdits.velocity(all, setOf(a, c), 0.337)
        assertEquals(listOf(0.34, 0.5, 0.34), e.notes.map { it.velocity })
        assertEquals(2, e.chosen.size)
        assertEquals(1.0, NoteEdits.velocity(all, setOf(a), 7.0).notes[0].velocity, 0.0)
        assertEquals(0.0, NoteEdits.velocity(all, setOf(a), -1.0).notes[0].velocity, 0.0)
    }

    @Test fun `copied notes paste after themselves, in time`() {
        val clip = NoteEdits.clip(listOf(b, c), 1.0, "p")!!
        assertEquals(1.0, clip.origin, 0.0)
        assertEquals(2.0, clip.span, 0.0)
        assertEquals(listOf(0.0, 1.0), clip.notes.map { it.start })
        assertEquals(0.5, clip.notes[0].velocity, 0.0)
        val p = NoteEdits.paste(all, clip, clip.origin + clip.span, 8.0)
        assertEquals(all + listOf(Note(3.0, 0.5, 64, 0.5), Note(4.0, 1.0, 67)), p.notes)
        assertEquals(2, p.pasted.size); assertEquals(0, p.beyond); assertEquals(0, p.doubles)
        assertNull(NoteEdits.clip(emptyList(), 0.25))
        // a span is at least one step, and is rounded up to the grid
        assertEquals(0.5, NoteEdits.clip(listOf(Note(0.0, 0.3, 60)), 0.5)!!.span, 0.0)
    }

    @Test fun `a paste leaves out what would never sound and what is already there`() {
        val clip = NoteEdits.clip(listOf(b, c), 1.0)!!
        // at beat 3 of a 4-beat pattern the second note would start at 4: left out
        val p = NoteEdits.paste(all, clip, 3.0, 4.0)
        assertEquals(1, p.beyond); assertEquals(1, p.pasted.size)
        assertEquals(4, p.notes.size)
        // pasted where they were copied from: nothing is doubled
        val same = NoteEdits.paste(all, clip, clip.origin, 4.0)
        assertEquals(2, same.doubles); assertEquals(all, same.notes)
    }

    private fun project(): Project {
        val p = Starter.project("T")
        return p
    }

    @Test fun `deleting a pattern takes its blocks, and its file, and undoing brings them back`() {
        val p = project()
        val id = p.arrangement.first().pattern
        val uses = p.arrangement.count { it.pattern == id }
        val q = Removal.pattern(p, id)
        assertFalse(id in q.patterns)
        assertEquals(p.arrangement.size - uses, q.arrangement.size)
        assertEquals(p.instruments, q.instruments); assertEquals(p.tracks, q.tracks)
        val ask = Removal.askPattern(p, id)
        assertTrue(ask, ask.contains("patterns/$id.json") && ask.contains("Undo") && ask.contains(if (uses == 1) "1 block" else "$uses blocks"))

        val dir = TestKit.tempDir()
        ProjectFiles.write(dir, p)
        assertTrue(File(dir, "patterns/$id.json").isFile)
        ProjectFiles.write(dir, q, p)
        assertFalse(File(dir, "patterns/$id.json").exists())
        val read = ProjectFiles.read(dir)
        assertEquals(emptyList<Problem>(), read.errors)
        assertEquals(q, read.project)
        ProjectFiles.write(dir, p, q)
        assertEquals(p, ProjectFiles.read(dir).project)
    }

    @Test fun `deleting an instrument takes the tracks it plays and leaves the patterns`() {
        val p = project()
        val t = p.tracks.first()
        val q = Removal.instrument(p, t.instrument)
        assertFalse(t.instrument in q.instruments)
        assertTrue(q.tracks.none { it.instrument == t.instrument })
        assertTrue(q.arrangement.none { it.track == t.id })
        assertEquals(p.patterns, q.patterns)
        val ask = Removal.askInstrument(p, t.instrument)
        assertTrue(ask, ask.contains("The track ${t.name}") && ask.contains("The patterns stay") && ask.contains("instruments/${t.instrument}.json"))

        val dir = TestKit.tempDir()
        ProjectFiles.write(dir, p)
        ProjectFiles.write(dir, q, p)
        assertFalse(File(dir, "instruments/${t.instrument}.json").exists())
        val read = ProjectFiles.read(dir)
        assertEquals(emptyList<Problem>(), read.errors)
        assertEquals(q, read.project)
    }

    @Test fun `the question about a sampler says its recording stays, and about an unused instrument that no track plays it`() {
        val p = project().let { it.copy(instruments = it.instruments + ("take" to SamplerInstrument("take", "Take", "samples/take-1.wav"))) }
        val ask = Removal.askInstrument(p, "take")
        assertTrue(ask, ask.startsWith("No track plays it.") && ask.contains("samples/take-1.wav stays"))
    }

    @Test fun `a take is heard back as it was recorded, once, and the engine says when it is over`() {
        val e = Engine()
        val take = FloatArray(1000) { Math.sin(it * 0.05).toFloat() * 0.5f }
        val out = FloatArray(2048 * 2)
        e.listen(take)
        assertTrue(e.listening)
        e.render(out, 2048)
        for (i in take.indices) { assertEquals(take[i], out[i * 2], 0f); assertEquals(take[i], out[i * 2 + 1], 0f) }
        for (i in take.size until 2048) assertEquals(0f, out[i * 2], 0f)
        assertFalse(e.listening)
        // and nothing more of it afterwards
        e.render(out, 256)
        assertTrue(out.take(512).all { it == 0f })
    }

    @Test fun `stopping a take fades it out within a few milliseconds`() {
        val e = Engine()
        val take = FloatArray(44100) { 0.5f }
        val out = FloatArray(1024 * 2)
        e.listen(take)
        e.render(out, 1024)
        assertEquals(0.5f, out[2046], 0f)
        e.stopListening()
        e.render(out, 1024)
        // falling all the way, never rising, silent well before the end of this buffer
        for (i in 1 until 1024) assertTrue(out[i * 2] <= out[i * 2 - 2])
        assertTrue(out[0] < 0.5f && out[0] > 0.4f)
        assertEquals(0f, out[600], 0f)
        assertFalse(e.listening)
        // listening again starts from the beginning
        e.listen(FloatArray(10) { 0.25f })
        e.render(out, 256)
        assertEquals(0.25f, out[0], 0f)
        assertEquals(0f, out[20], 0f)
    }

    @Test fun `listening back does not disturb the piece, and a render never has it`() {
        val p = TestKit.one(listOf(Note(0.0, 1.0, 69)))
        val plain = Render.project(p, null)
        val e = Engine()
        e.setScore(Score.build(p, null))
        e.play()
        e.listen(FloatArray(300) { 0.1f })
        val out = FloatArray(1024 * 2)
        e.render(out, 1024)
        for (i in 0 until 1024) {
            val want = (plain.samples[i * 2] + if (i < 300) 0.1f else 0f).coerceIn(-1f, 1f)
            assertEquals(want, out[i * 2], 1e-6f)
        }
    }

    @Test fun `what a render gave is said the same by the tool and the window`() {
        val r = Render.project(TestKit.one(listOf(Note(0.0, 1.0, 69))), null)
        val said = Render.said(r)
        assertTrue(said, Regex("""[\d.]+ seconds, loudest sample 0\.\d+""").containsMatchIn(said))
        assertEquals("0 seconds, loudest sample 0 (silent)", Render.said(Rendered(FloatArray(0), 0, 44100, 0f)))
        assertTrue(Render.said(Rendered(FloatArray(0), 44100, 44100, 1.2f)).contains("too loud"))
    }
}
