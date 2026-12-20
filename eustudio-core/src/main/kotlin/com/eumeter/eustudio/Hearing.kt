package com.eumeter.eustudio

import java.io.File

/**
 * ONE SOUND, HEARD BY ITSELF ("Hear it"): the chosen track's sound rendered
 * on its own and handed over whole, to be played beside whatever else sounds.
 * Nothing of the mix stands in its way: a track that is muted, turned down or
 * silent because another is soloed is still heard, because the question is
 * what this sound is, not how it sits in the piece. Its effects are heard.
 */
object Hearing {
    /** [samples] is one channel at the rate asked for; [why] says why there is nothing to hear, when there is not. */
    class Heard(val samples: FloatArray, val why: String?)

    /** [track]'s sound: on [pitch], or on its own note (a kit: its pieces, one after the other). */
    fun sound(p: Project, track: String, folder: File?, rate: Int, pitch: Int? = null): Heard {
        val t = p.track(track) ?: return Heard(FloatArray(0), "Add a track first, then its sound can be heard")
        val i = p.instruments[t.instrument]
            ?: return Heard(FloatArray(0), if (t.instrument.isEmpty()) "${t.name} plays recordings as they are: press Play to hear them" else "${t.name}'s sound (${t.instrument}) is not among the piece's files")
        val notes: List<Note> = when (i) {
            is WaveInstrument -> {
                // long enough to hear how it begins and settles, and where it was drawn, its loudness
                val secs = (i.drawnEnvelope?.seconds ?: (i.envelope.attack + i.envelope.decay + 0.4)).coerceIn(0.6, 3.0)
                listOf(Note(0.0, secs, pitch ?: middle(p, t), 0.85))
            }
            is SamplerInstrument -> listOf(Note(0.0, 3.0, pitch ?: i.rootPitch, 0.85))
            is DrumInstrument -> if (pitch != null) listOf(Note(0.0, 0.2, pitch, 0.9)) else i.pieces.sortedBy { it.pitch }.mapIndexed { k, d -> Note(k * 0.3, 0.2, d.pitch, 0.9) }
        }
        // the lengths above are seconds; the tempo is the piece's, so an echo timed in beats is heard as it will be
        val beats = p.tempo / 60.0
        val timed = notes.map { it.copy(start = it.start * beats, length = it.length * beats) }
        val alone = Project(
            tempo = p.tempo, tracks = listOf(t.copy(gain = 1.0, pan = 0.0, mute = false, solo = false)), instruments = mapOf(i.id to i),
            patterns = mapOf("one" to Pattern("one", "", timed.maxOfOrNull { it.start + it.length } ?: 1.0, timed)), arrangement = listOf(Placement(t.id, "one", 0.0)),
        )
        val heard = mono(Render.project(alone, folder, rate))
        val why = if (heard.any { Math.abs(it) > 0.0005f }) null else when {
            i.gain <= 0.0 -> "${i.name} is silent: its level is at zero"
            i is WaveInstrument && i.wave.all { Math.abs(it) < 0.001 } -> "${i.name} is silent: its wave is a flat line. Draw one"
            i is SamplerInstrument -> "${i.name} is silent: its recording (${i.sample}) is missing or has no sound in it"
            i is DrumInstrument && i.pieces.isEmpty() -> "${i.name} has no drums in it"
            else -> "${i.name} is silent as it is set"
        }
        return Heard(heard, why)
    }

    /** A note in the middle of what the track plays, so a bass is heard low; middle C when it plays nothing yet. */
    private fun middle(p: Project, t: Track): Int {
        val used = p.arrangement.filter { it.track == t.id }.mapNotNull { p.patterns[it.pattern] }.flatMap { it.notes }.map { it.pitch }.sorted()
        return if (used.isEmpty()) 60 else used[used.size / 2]
    }

    /** The first [beats] of a piece, as one channel: a feel heard before it is chosen. */
    fun start(p: Project, folder: File?, rate: Int, beats: Double): FloatArray =
        mono(Render.project(p.copy(arrangement = p.arrangement.filter { it.at < beats }.map { it.copy(length = minOf(p.lengthOf(it), beats - it.at)) }, clips = emptyList()), folder, rate))

    private fun mono(r: Rendered) = FloatArray(r.frames) { (r.samples[it * 2] + r.samples[it * 2 + 1]) / 2 }

    /** What [why] found: [nothing] = there is nothing at all to play; otherwise it plays, and [say] is why it is not heard. */
    class Silence(val say: String, val nothing: Boolean)

    /** Why Play would be silent; null when it would not be. [looping]: only the part that goes round plays. */
    fun why(p: Project, looping: Boolean = false): Silence? {
        if (p.tracks.isEmpty()) return Silence("There is nothing to hear yet: add a track first", true)
        fun notesIn(pl: Placement) = p.patterns[pl.pattern]?.let { b -> b.notes.filter { it.start < minOf(b.length, p.lengthOf(pl)) } }.orEmpty()
        val full = p.arrangement.filter { pl -> p.instruments[p.track(pl.track)?.instrument] != null && notesIn(pl).isNotEmpty() }
        if (full.isEmpty() && p.clips.isEmpty()) return Silence("There is nothing to hear yet: no block has notes in it. Play, hum or write some first", true)
        val solo = p.tracks.any { it.solo }
        fun open(id: String) = p.track(id)?.let { !it.mute && (!solo || it.solo) } == true
        if (full.none { open(it.track) } && p.clips.none { open(it.track) })
            return Silence(if (solo) "Nothing is heard: the track that plays alone (Solo) has nothing in it" else "Nothing is heard: every track with something in it is muted", false)
        if (full.none { open(it.track) && p.track(it.track)!!.gain > 0 } && p.clips.none { open(it.track) && p.track(it.track)!!.gain > 0 }) return Silence("Nothing is heard: the tracks' levels are at zero", false)
        if (p.masterGain <= 0.0) return Silence("Nothing is heard: the level of the whole mix is at zero", false)
        val l = p.loop
        if (looping && l != null) {
            // does any note of any repeat of a block begin inside the part that goes round
            val inside = full.any { pl ->
                val b = p.patterns.getValue(pl.pattern); val len = p.lengthOf(pl)
                var rep = maxOf(0, Math.floor((l.from - pl.at) / b.length).toInt())
                var hit = false
                while (!hit && rep * b.length < len && pl.at + rep * b.length < l.to) { hit = b.notes.any { n -> val at = rep * b.length + n.start; at < len && pl.at + at in l.from..(l.to - 1e-9) }; rep++ }
                hit
            } || p.clips.any { it.at < l.to && it.at + p.beatsOf(it) > l.from }
            if (!inside) return Silence("Nothing is heard: the part that loops has no notes in it", false)
        }
        return null
    }

    /** Where the last note or recording has ended, in beats: Play from beyond it would only be a silence to the end. */
    fun lastSound(p: Project): Double = maxOf(
        p.clips.maxOfOrNull { it.at + p.beatsOf(it) } ?: 0.0,
        p.arrangement.maxOfOrNull { pl ->
            val b = p.patterns[pl.pattern]
            if (b == null || b.notes.isEmpty() || b.length <= 0) 0.0 else {
                val len = p.lengthOf(pl)
                if (len > b.length + 1e-9) pl.at + len else pl.at + (b.notes.filter { it.start < len }.maxOfOrNull { minOf(len, it.start + it.length) } ?: 0.0)
            }
        } ?: 0.0,
    )
}
