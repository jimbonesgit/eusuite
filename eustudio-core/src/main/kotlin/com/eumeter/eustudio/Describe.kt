package com.eumeter.eustudio

/**
 * A PROJECT IN PLAIN WORDS: what a helper reads to check that the files say
 * what was meant, and what the editor's quiet line is made from when the
 * files change under it.
 */
object Describe {
    private fun n(d: Double) = Json.number(Math.round(d * 1000.0) / 1000.0)
    private fun count(k: Int, one: String, many: String = one + "s") = "$k ${if (k == 1) one else many}"

    /** "bar 3" or "bar 3 beat 2.5": where a beat count falls, counting bars and beats from 1. */
    fun barBeat(p: Project, beats: Double): String {
        val bar = Math.floor(beats / p.barBeats + 1e-9).toInt()
        val rest = beats - bar * p.barBeats
        return "bar ${bar + 1}" + if (rest > 1e-6) " beat ${n(rest + 1)}" else ""
    }

    private fun kind(i: Instrument?): String = when (i) {
        is WaveInstrument -> "a drawn wave of ${i.wave.size} points" + (if (i.filter != null) ", low-pass at ${n(i.filter.cutoff)} Hz" else "") +
            (if (i.drawnEnvelope != null) ", with a drawn loudness shape" else "")
        is SamplerInstrument -> "the recording ${i.sample} played at pitch (as recorded at ${Pitch.name(i.rootPitch)})" + if (i.loop) ", looping" else ""
        is DrumInstrument -> "a drum kit: " + i.pieces.joinToString(", ") { "${it.name} on ${Pitch.name(it.pitch)} (${it.pitch})" }
        null -> "missing"
    }

    /** One effect in words: what it is and what it is set to. */
    fun effect(e: Effect, tempo: Double): String = when (e) {
        is FilterEffect -> "${if (e.high) "high-pass" else "low-pass"} filter at ${n(e.cutoff)} Hz" + if (e.resonance > 0) ", resonance ${n(e.resonance)}" else ""
        is DelayEffect -> "delay of ${e.beats?.let { "${n(it)} beats (${n(e.seconds(tempo))} s)" } ?: "${n(e.time)} s"}, feedback ${n(e.feedback)}, mix ${n(e.mix)}"
        is ReverbEffect -> "reverb, size ${n(e.size)}, damp ${n(e.damp)}, mix ${n(e.mix)}"
        is CompressorEffect -> "compressor above ${n(e.threshold)} at ${n(e.ratio)}:1" + if (e.gain != 1.0) ", gain ${n(e.gain)}" else ""
        is LimiterEffect -> "limiter at ${n(e.ceiling)}"
        is UnknownEffect -> "an effect of an unknown kind \"${e.kind}\" (not played)"
    } + if (e.on || e is UnknownEffect) "" else " (off)"

    private fun effects(list: List<Effect>, tempo: Double): String = list.joinToString(", then ") { effect(it, tempo) }

    private fun notesLine(p: Pattern): String {
        if (p.notes.isEmpty()) return "no notes"
        val lo = p.notes.minOf { it.pitch }; val hi = p.notes.maxOf { it.pitch }
        val range = if (lo == hi) Pitch.name(lo) else "${Pitch.name(lo)} to ${Pitch.name(hi)}"
        val first = p.notes.sortedWith(compareBy({ it.start }, { it.pitch })).take(12).joinToString(" ") { Pitch.name(it.pitch) + "@" + n(it.start) }
        return "${count(p.notes.size, "note")}, $range; in order (pitch@beat): $first" + if (p.notes.size > 12) " …" else ""
    }

    fun project(p: Project, sampleRate: Int = 44100): String {
        val b = StringBuilder()
        val seconds = p.endBeats * 60.0 / p.tempo
        b.append("\"${p.name.ifEmpty { "(no name)" }}\": ${n(p.tempo)} beats a minute, ${p.beatsPerBar}/${p.beatUnit}")
        if (p.key != null) b.append(", key ${p.key}")
        b.append(".\n")
        if (p.arrangement.isEmpty() && p.clips.isEmpty()) b.append("Nothing is placed on the timeline yet, so nothing plays.\n")
        else b.append("It lasts ${n(p.endBeats / p.barBeats)} bars (${n(p.endBeats)} beats, ${n(seconds)} seconds). A bar is ${n(p.barBeats)} beats.\n")
        if (p.loop != null) b.append("When looping it goes round from ${barBeat(p, p.loop.from)} to ${barBeat(p, p.loop.to)}.\n")
        b.append("Master gain ${n(p.masterGain)}.\n")
        if (p.masterEffects.isNotEmpty()) b.append("The whole mix passes through: ${effects(p.masterEffects, p.tempo)}.\n")
        val anySolo = p.tracks.any { it.solo }
        b.append("\nTracks (${p.tracks.size}):\n")
        p.tracks.forEachIndexed { k, t ->
            val inst = p.instruments[t.instrument]
            val state = when { t.mute -> ", MUTED"; anySolo && !t.solo -> ", silent (another track is soloed)"; t.solo -> ", SOLO"; else -> "" }
            val by = if (t.instrument.isEmpty()) "no instrument (it plays the recordings placed on it)" else "played by ${inst?.name ?: "?"} [${t.instrument}], ${kind(inst)}"
            b.append("  ${k + 1}. ${t.name} [${t.id}]: $by; gain ${n(t.gain)}, pan ${n(t.pan)}$state\n")
            if (t.effects.isNotEmpty()) b.append("       through: ${effects(t.effects, p.tempo)}\n")
            val placed = p.arrangement.filter { it.track == t.id }.sortedBy { it.at }
            val heard = p.clips.filter { it.track == t.id }.sortedBy { it.at }
            if (placed.isEmpty() && heard.isEmpty()) b.append("       nothing placed\n")
            for (c in heard) b.append("       ${barBeat(p, c.at)} to ${barBeat(p, Math.round((c.at + p.beatsOf(c)) * 1000.0) / 1000.0)}: the recording ${c.file}, ${n(c.length)} s of it" +
                (if (c.start > 0) " from ${n(c.start)} s in" else "") + (if (c.gain != 1.0) ", gain ${n(c.gain)}" else "") + "\n")
            for (pl in placed) {
                val pat = p.patterns[pl.pattern]
                val len = p.lengthOf(pl)
                val times = if (pat != null && pat.length > 0 && len > pat.length + 1e-9) ", played ${n(len / pat.length)} times" else if (pat != null && len < pat.length - 1e-9) ", cut short" else ""
                b.append("       ${barBeat(p, pl.at)} to ${barBeat(p, pl.at + len)}: ${pat?.name ?: "?"} [${pl.pattern}]$times, ${count(pat?.notes?.size ?: 0, "note")}\n")
            }
        }
        b.append("\nPatterns (${p.patterns.size}):\n")
        for (pat in p.patterns.values) {
            val used = p.arrangement.count { it.pattern == pat.id }
            b.append("  ${pat.name} [${pat.id}]: ${n(pat.length)} beats (${n(pat.length / p.barBeats)} bars); ${notesLine(pat)}" +
                (if (pat.heard.isNotEmpty()) "; made from ${count(pat.heard.size, "heard note")}" else "") + (if (used == 0) "; not placed anywhere" else "") + "\n")
        }
        val unused = p.instruments.values.filter { i -> p.tracks.none { it.instrument == i.id } }
        if (unused.isNotEmpty()) {
            b.append("\nInstruments no track uses:\n")
            for (i in unused) b.append("  ${i.name} [${i.id}]: ${kind(i)}\n")
        }
        return b.toString()
    }

    /**
     * What differs between two readings of a project, in one line, or null
     * when nothing does. Written for the line the editor shows after the files
     * changed under it: what a person would want to know, most telling first.
     */
    fun changes(old: Project, new: Project): String? {
        val out = ArrayList<String>()
        if (old.tempo != new.tempo) out += "tempo ${n(old.tempo)} → ${n(new.tempo)}"
        if (old.beatsPerBar != new.beatsPerBar || old.beatUnit != new.beatUnit) out += "time ${new.beatsPerBar}/${new.beatUnit}"
        if (old.key != new.key) out += if (new.key != null) "key ${new.key}" else "key removed"
        if (old.name != new.name) out += "renamed \"${new.name}\""
        if (old.masterGain != new.masterGain) out += "master gain ${n(new.masterGain)}"
        if (old.masterEffects != new.masterEffects) out += "the mix's effects changed"
        if (old.loop != new.loop) out += "loop range changed"
        val oldT = old.tracks.associateBy { it.id }; val newT = new.tracks.associateBy { it.id }
        for (t in new.tracks) if (t.id !in oldT) out += "new track ${t.name}"
        for (t in old.tracks) if (t.id !in newT) out += "track ${t.name} removed"
        for (t in new.tracks) {
            val o = oldT[t.id] ?: continue
            if (o == t) continue
            val what = ArrayList<String>()
            if (o.mute != t.mute) what += if (t.mute) "muted" else "unmuted"
            if (o.solo != t.solo) what += if (t.solo) "soloed" else "solo off"
            if (o.gain != t.gain) what += "gain ${n(t.gain)}"
            if (o.pan != t.pan) what += "pan ${n(t.pan)}"
            if (o.instrument != t.instrument) what += "now played by ${new.instruments[t.instrument]?.name ?: t.instrument}"
            if (o.effects != t.effects) what += "effects changed"
            if (o.name != t.name) what += "renamed"
            out += "track ${t.name}: " + what.ifEmpty { listOf("changed") }.joinToString(", ")
        }
        if (old.tracks.map { it.id } != new.tracks.map { it.id } && oldT.keys == newT.keys) out += "tracks reordered"
        for (i in new.instruments.values) {
            val o = old.instruments[i.id]
            if (o == null) out += "new instrument ${i.name}"
            else if (o != i) out += "instrument ${i.name} changed" + if (o is WaveInstrument && i is WaveInstrument && o.wave != i.wave) " (its wave)" else ""
        }
        for (i in old.instruments.values) if (i.id !in new.instruments) out += "instrument ${i.name} removed"
        for (p in new.patterns.values) {
            val o = old.patterns[p.id]
            if (o == null) out += "new pattern ${p.name} (${count(p.notes.size, "note")})"
            else if (o != p) out += "pattern ${p.name}: " + when {
                o.notes.size != p.notes.size -> "${o.notes.size} → ${count(p.notes.size, "note")}"
                o.notes != p.notes -> "notes changed"
                o.length != p.length -> "now ${n(p.length)} beats"
                else -> "changed"
            }
        }
        for (p in old.patterns.values) if (p.id !in new.patterns) out += "pattern ${p.name} removed"
        if (old.arrangement.toSet() != new.arrangement.toSet()) out += "timeline: ${old.arrangement.size} → ${count(new.arrangement.size, "placement")}"
        if (old.clips.toSet() != new.clips.toSet()) out += if (old.clips.size != new.clips.size) "recordings on the timeline: ${old.clips.size} → ${new.clips.size}" else "a recording on the timeline moved or trimmed"
        if (out.isEmpty()) return if (old == new) null else "small changes"
        return if (out.size <= 4) out.joinToString("; ") else out.take(3).joinToString("; ") + "; and ${out.size - 3} more"
    }
}

/** A project to begin from: nothing written, but a sound to play and a kit to tap, so the first note can be heard at once. */
object Starter {
    /** A soft, slightly bright cycle: a sine with a little of its second and third overtones. */
    fun softWave(points: Int = 64): List<Double> = List(points) { i ->
        val x = 2.0 * Math.PI * i / points
        Math.round((0.7 * Math.sin(x) + 0.2 * Math.sin(2 * x) + 0.1 * Math.sin(3 * x)) * 1000.0) / 1000.0
    }

    fun kit(id: String = "kit", name: String = "Kit") = DrumInstrument(id, name, listOf(
        DrumPiece(36, "Kick", tune = 50.0, sweep = 3.0, noise = 0.02, colour = 1000.0, decay = 0.35, gain = 1.0),
        DrumPiece(38, "Snare", tune = 180.0, sweep = 0.5, noise = 0.7, colour = 1500.0, decay = 0.2, gain = 0.8),
        DrumPiece(39, "Clap", tune = 400.0, sweep = 0.0, noise = 1.0, colour = 900.0, decay = 0.12, gain = 0.7),
        DrumPiece(42, "Closed hat", tune = 400.0, sweep = 0.0, noise = 1.0, colour = 7000.0, decay = 0.05, gain = 0.5),
        DrumPiece(45, "Tom", tune = 110.0, sweep = 1.0, noise = 0.05, colour = 1000.0, decay = 0.3, gain = 0.8),
        DrumPiece(46, "Open hat", tune = 400.0, sweep = 0.0, noise = 1.0, colour = 6000.0, decay = 0.3, gain = 0.45),
    ))

    fun project(name: String): Project {
        val wave = WaveInstrument("soft-wave", "Soft wave", softWave())
        val kit = kit()
        val tune = Pattern("tune", "Tune", 4.0)
        val beat = Pattern("beat", "Beat", 4.0)
        return Project(
            name = name, tempo = 100.0,
            tracks = listOf(Track("melody", "Melody", wave.id), Track("drums", "Drums", kit.id)),
            arrangement = listOf(Placement("melody", tune.id, 0.0), Placement("drums", beat.id, 0.0)),
            instruments = linkedMapOf(kit.id to kit, wave.id to wave),
            patterns = linkedMapOf(beat.id to beat, tune.id to tune),
        )
    }
}
