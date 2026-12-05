package com.eumeter.eustudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FormatTest {

    private fun full(folder: File): Project {
        // a real recording for the sampler to name
        val tone = FloatArray(4410) { (0.5 * Math.sin(2.0 * Math.PI * 440 * it / 44100)).toFloat() }
        Wav.write(File(folder, "samples/hum.wav"), tone, 1, 44100)
        val wave = WaveInstrument("lead", "Lead", TestKit.sine(32).map { Math.round(it * 1000) / 1000.0 }, Envelope(0.02, 0.2, 0.6, 0.3),
            DrawnEnvelope(1.5, listOf(0.0, 1.0, 0.4)), Filter(1800.0, 0.3), gain = 0.7, pan = -0.25)
        val sampler = SamplerInstrument("voice", "Voice", "samples/hum.wav", rootPitch = 69, start = 0.01, end = 0.09, loop = true)
        val kit = Starter.kit()
        return Project(
            name = "Round trip", tempo = 96.5, beatsPerBar = 6, beatUnit = 8, key = "D minor", masterGain = 0.9, loop = LoopRange(0.0, 6.0),
            tracks = listOf(Track("t1", "Tune", "lead", 0.8, 0.1), Track("t2", "Voice", "voice", mute = true), Track("t3", "Drums", "kit", solo = true)),
            arrangement = listOf(Placement("t1", "a", 0.0, 6.0), Placement("t1", "a", 6.0), Placement("t3", "b", 0.0)),
            instruments = linkedMapOf("kit" to kit, "lead" to wave, "voice" to sampler),
            patterns = linkedMapOf(
                "a" to Pattern("a", "A part", 3.0, listOf(Note(0.0, 1.0, 62, 0.8), Note(1.0, 0.5, 65, 0.6), Note(1.5, 1.5, 69, 1.0)),
                    heard = listOf(HeardNote(0.03, 0.9, 62.2))),
                "b" to Pattern("b", "Beat", 3.0, listOf(Note(0.0, 0.25, 36), Note(1.5, 0.25, 38))),
            ),
        )
    }

    @Test fun `a project written and read back is the same project`() {
        val folder = TestKit.tempDir()
        val p = full(folder)
        ProjectFiles.write(folder, p)
        val back = ProjectFiles.read(folder)
        assertEquals(emptyList<Problem>(), back.problems)
        assertEquals(p, back.project)
    }

    @Test fun `writing again changes no file`() {
        val folder = TestKit.tempDir()
        val p = full(folder)
        assertEquals(6, ProjectFiles.write(folder, p).size)
        val before = ProjectFiles.stamp(folder)
        assertEquals(emptyList<String>(), ProjectFiles.write(folder, p))
        assertEquals(before, ProjectFiles.stamp(folder))
        // one pattern edited: one file written
        val edited = p.copy(patterns = p.patterns + ("b" to p.patterns.getValue("b").copy(notes = emptyList())))
        assertEquals(listOf("patterns/b.json"), ProjectFiles.write(folder, edited, p))
    }

    @Test fun `what was removed in the editor is removed on disk, what the editor never knew is left`() {
        val folder = TestKit.tempDir()
        val p = full(folder)
        ProjectFiles.write(folder, p)
        File(folder, "patterns/mine.json").writeText("{ \"name\": \"Mine\", \"length\": 4, \"notes\": [] }")
        val less = p.copy(patterns = p.patterns - "b", arrangement = p.arrangement.filter { it.pattern != "b" })
        ProjectFiles.write(folder, less, p)
        assertFalse(File(folder, "patterns/b.json").exists())
        assertTrue(File(folder, "patterns/mine.json").exists())
    }

    @Test fun `keys this version does not know are kept where they were and said as notes`() {
        val folder = TestKit.tempDir()
        ProjectFiles.write(folder, Starter.project("x"))
        File(folder, "project.json").writeText("""
            { "format": 1, "name": "x", "tempo": 100, "mood": "wistful", "master": { "gain": 0.8, "limiter": "soft" },
              "tracks": [ { "id": "melody", "name": "Melody", "instrument": "soft-wave", "colour": "amber" } ],
              "arrangement": [ { "track": "melody", "pattern": "tune", "at": 0, "why": "the hook" } ] }
        """.trimIndent())
        File(folder, "patterns/tune.json").writeText("""{ "name": "Tune", "length": 4, "idea": "rising", "notes": [ { "start": 0, "length": 1, "pitch": 60, "accent": true } ] }""")
        val loaded = ProjectFiles.read(folder)
        assertEquals(emptyList<Problem>(), loaded.errors)
        assertEquals(6, loaded.problems.size)
        assertTrue(loaded.problems.any { it.file == "project.json" && it.field == "tracks[0].colour" && !it.error })
        val out = TestKit.tempDir()
        ProjectFiles.write(out, loaded.project!!)
        @Suppress("UNCHECKED_CAST") val pj = Json.parse(File(out, "project.json").readText()) as Map<String, Any?>
        assertEquals("wistful", pj["mood"])
        assertEquals("soft", (pj["master"] as Map<*, *>)["limiter"])
        assertEquals("amber", ((pj["tracks"] as List<*>)[0] as Map<*, *>)["colour"])
        assertEquals("the hook", ((pj["arrangement"] as List<*>)[0] as Map<*, *>)["why"])
        @Suppress("UNCHECKED_CAST") val pat = Json.parse(File(out, "patterns/tune.json").readText()) as Map<String, Any?>
        assertEquals("rising", pat["idea"])
        assertEquals(true, ((pat["notes"] as List<*>)[0] as Map<*, *>)["accent"])
        // and a second reading of what was written is the same project
        assertEquals(loaded.project, ProjectFiles.read(out).project)
    }

    @Test fun `json keeps the order of keys, reads back what it writes, and names the line of a mistake`() {
        val text = "{\n  \"zebra\": 1,\n  \"apple\": [1, 2.5, -3e2],\n  \"m\": { \"t\": true, \"n\": null, \"s\": \"a\\\"b\\n\\u00e9\" }\n}\n"
        @Suppress("UNCHECKED_CAST") val v = Json.parse(text) as Map<String, Any?>
        assertEquals(listOf("zebra", "apple", "m"), v.keys.toList())
        assertEquals(listOf(1.0, 2.5, -300.0), v["apple"])
        assertEquals("a\"b\né", (v["m"] as Map<*, *>)["s"])
        assertEquals(v, Json.parse(Json.write(v)))
        try { Json.parse("{\n  \"a\": 1,\n  \"b\": [1, 2,]\n}"); throw AssertionError("should not parse") }
        catch (e: JsonError) { assertEquals(3, e.line); assertTrue(e.message!!.contains("last comma")) }
        try { Json.parse("{ \"a\": 1,\n}"); throw AssertionError("should not parse") }
        catch (e: JsonError) { assertEquals(2, e.line) }
    }

    @Test fun `a long wave is written as rows of numbers and a note on one line`() {
        val text = ProjectFiles.instrumentJson(WaveInstrument("w", "W", List(40) { it / 100.0 }))
        val rows = text.lines().filter { it.trim().startsWith("0") }
        assertEquals(3, rows.size)
        val pat = ProjectFiles.patternJson(Pattern("p", "P", 4.0, listOf(Note(0.0, 1.0, 60), Note(1.0, 1.0, 62))))
        assertTrue(pat, pat.contains("    { \"start\": 1, \"length\": 1, \"pitch\": 62, \"velocity\": 0.8 }\n"))
    }

    // ── validation ───────────────────────────────────────────────────────

    private fun starter(): File = TestKit.tempDir().also { ProjectFiles.write(it, Starter.project("v")) }
    private fun problems(folder: File) = ProjectFiles.read(folder).errors.map { "${it.file}|${it.field}" }

    @Test fun `the starting project has nothing wrong`() {
        val l = ProjectFiles.read(starter())
        assertEquals(emptyList<Problem>(), l.problems)
        assertEquals(Starter.project("v"), l.project)
    }

    @Test fun `a folder without project json is said plainly`() {
        val l = ProjectFiles.read(TestKit.tempDir())
        assertNull(l.project)
        assertEquals("project.json", l.errors.single().file)
    }

    @Test fun `mistakes name their file and field, and the rest still loads`() {
        val f = starter()
        File(f, "project.json").writeText("""
            { "format": 1, "name": "v", "tempo": "fast", "timeSignature": [4, 3],
              "tracks": [ { "id": "melody", "name": "Melody", "instrument": "soft-wav", "gain": 9 },
                          { "id": "Drums!", "instrument": "kit" }, { "name": "no id", "instrument": "kit" } ],
              "arrangement": [ { "track": "melody", "pattern": "tuen", "at": 0 }, { "track": "bass", "pattern": "tune", "at": -1 } ] }
        """.trimIndent())
        File(f, "patterns/tune.json").writeText("""{ "name": "Tune", "length": 4, "notes": [ { "start": 0, "length": 1, "pitch": 160 }, { "start": 4, "length": 1, "pitch": 60 }, { "length": 1, "pitch": 60.5 } ] }""")
        File(f, "patterns/beat.json").writeText("{ \"name\": \"Beat\", \"length\": 4, \"notes\": [ }")
        File(f, "instruments/soft-wave.json").writeText("""{ "type": "wave", "name": "S", "wave": [0, 0.5, 3, "x"], "envelope": { "sustain": 2 }, "filter": { "cutoff": 5 } }""")
        File(f, "instruments/odd.json").writeText("""{ "type": "organ", "name": "O" }""")
        File(f, "instruments/tape.json").writeText("""{ "type": "sampler", "name": "T", "sample": "../secret.wav" }""")
        File(f, "instruments/gone.json").writeText("""{ "type": "sampler", "name": "G", "sample": "samples/none.wav" }""")
        val loaded = ProjectFiles.read(f)
        val got = loaded.errors.map { "${it.file}|${it.field}" }
        for (want in listOf(
            "project.json|tempo", "project.json|timeSignature", "project.json|tracks[0].instrument", "project.json|tracks[0].gain",
            "project.json|tracks[1].id", "project.json|tracks[2].id", "project.json|arrangement[0].pattern", "project.json|arrangement[1].track",
            "project.json|arrangement[1].at", "patterns/tune.json|notes[0].pitch", "patterns/tune.json|notes[1].start", "patterns/tune.json|notes[2].start",
            "patterns/tune.json|notes[2].pitch", "patterns/beat.json|", "instruments/soft-wave.json|wave[2]", "instruments/soft-wave.json|envelope.sustain",
            "instruments/soft-wave.json|filter.cutoff", "instruments/odd.json|type", "instruments/tape.json|sample", "instruments/gone.json|sample",
        )) assertTrue("expected $want in\n" + loaded.errors.joinToString("\n"), want in got)
        // what could be read was: the project is there, with the pattern whose file was fine
        assertNotNull(loaded.project)
        assertEquals(3, loaded.project!!.patterns.getValue("tune").notes.size)
        assertTrue(loaded.errors.first { it.field == "tracks[0].instrument" }.message.contains("soft-wave"))
        assertTrue(loaded.errors.first { it.file == "patterns/beat.json" }.message.contains("line 1"))
    }

    @Test fun `the editor's edit and a helper's edit of different pieces both stay`() {
        val base = Starter.project("m")
        val tune = base.patterns.getValue("tune"); val beat = base.patterns.getValue("beat")
        // the helper rewrote the beat, added a pattern and changed the tempo; the editor moved a note of the tune and muted a track
        val theirs = base.copy(tempo = 84.0, patterns = base.patterns + ("beat" to beat.copy(notes = listOf(Note(0.0, 0.25, 36)))) + ("fill" to Pattern("fill", "Fill", 4.0)))
        val mine = base.copy(patterns = base.patterns + ("tune" to tune.copy(notes = listOf(Note(1.0, 1.0, 64)))), tracks = base.tracks.map { it.copy(mute = it.id == "drums") })
        val both = Merge.three(base, theirs, mine)
        assertEquals(84.0, both.tempo, 0.0)
        assertEquals(1, both.patterns.getValue("beat").notes.size)
        assertEquals(64, both.patterns.getValue("tune").notes.single().pitch)
        assertTrue("fill" in both.patterns)
        assertTrue(both.tracks.first { it.id == "drums" }.mute)
        // both changed the same pattern: the edit made by hand is kept
        val clash = Merge.three(base, base.copy(patterns = base.patterns + ("tune" to tune.copy(length = 8.0))), mine)
        assertEquals(mine.patterns.getValue("tune"), clash.patterns.getValue("tune"))
        // a pattern the editor removed stays removed; one the helper removed is gone
        assertFalse("beat" in Merge.three(base, theirs, base.copy(patterns = base.patterns - "beat")).patterns)
        assertFalse("beat" in Merge.three(base, base.copy(patterns = base.patterns - "beat"), mine).patterns)
        assertEquals(base, Merge.three(base, base, base))
    }

    @Test fun `an id made from a name is a file name and never one taken`() {
        assertEquals("bass-line", Ids.from("Bass line!", emptyList()))
        assertEquals("bass-line-2", Ids.from("Bass line", listOf("bass-line")))
        assertEquals("item", Ids.from("???", emptyList()))
        assertTrue(Ids.valid("a_b-9")); assertFalse(Ids.valid("A b")); assertFalse(Ids.valid(""))
    }

    @Test fun `wav files of the common kinds are read, and what is written reads back`() {
        val x = FloatArray(1000) { (0.5 * Math.sin(it * 0.05)).toFloat() }
        val back = Wav.read(Wav.bytes(x, 1, 22050))
        assertEquals(22050, back.sampleRate); assertEquals(1000, back.mono.size)
        for (i in x.indices) assertEquals(x[i], back.mono[i], 1f / 20000)
        // stereo is mixed to one channel
        val st = FloatArray(200) { if (it % 2 == 0) 0.5f else -0.25f }
        val m = Wav.read(Wav.bytes(st, 2, 44100))
        assertEquals(100, m.mono.size); assertEquals(0.125f, m.mono[10], 1e-3f)
        try { Wav.read("not a wav at all".toByteArray()); throw AssertionError("should not read") } catch (e: java.io.IOException) { }
    }
}
