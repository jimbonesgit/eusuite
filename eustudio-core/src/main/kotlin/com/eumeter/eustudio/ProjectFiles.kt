package com.eumeter.eustudio

import com.eumeter.common.SafeFile
import java.io.File

/**
 * Something wrong, or worth knowing, in a project's files: which [file]
 * (a path inside the folder), which [field] ("tracks[1].instrument"), and
 * what. An [error] is something that will not play as written; a note is
 * only said (a key this version does not know, kept as it is).
 */
data class Problem(val file: String, val field: String, val message: String, val error: Boolean = true) {
    override fun toString(): String = (if (error) "" else "note: ") + file + (if (field.isEmpty()) "" else ": $field") + ": " + message
}

/** What reading a folder gave: the project as far as it could be read, and everything found wrong on the way. */
class Loaded(val project: Project?, val problems: List<Problem>) {
    val errors: List<Problem> get() = problems.filter { it.error }
}

/**
 * THE PROJECT ON DISK: a folder of plain files (FORMAT.md).
 *
 *     project.json            tempo, tracks, the arrangement
 *     instruments/<id>.json   one instrument each
 *     patterns/<id>.json      one pattern each
 *     samples/<name>.wav      recordings (played at pitch by a sampler, or as themselves on the timeline)
 *
 * READING IS TOLERANT: a file that cannot be read, or a value out of range,
 * is a [Problem] and the rest still loads (the value takes its default), so
 * a helper's half-finished edit never empties the editor. WRITING IS SAFE AND
 * QUIET: each file through the family's safe write, and only the files whose
 * text would change, so a watcher sees what really changed.
 */
object ProjectFiles {
    const val PROJECT = "project.json"
    const val INSTRUMENTS = "instruments"
    const val PATTERNS = "patterns"
    const val SAMPLES = "samples"
    const val FORMAT_DOC = "FORMAT.md"
    const val FORMAT = 1

    const val MIN_WAVE = 4
    const val MAX_WAVE = 8192
    const val MAX_TRACKS = 64

    // ── reading ──────────────────────────────────────────────────────────

    /** One file's reading: typed getters that say what was wrong and carry on with the default. */
    private class In(val file: String, val problems: MutableList<Problem>) {
        fun err(field: String, message: String) { problems += Problem(file, field, message) }

        private fun found(v: Any?): String = when (v) {
            null -> "nothing"
            is String -> "\"$v\""
            is Double -> Json.number(v)
            is Map<*, *> -> "an object"
            is List<*> -> "a list"
            else -> v.toString()
        }

        fun num(o: Map<String, Any?>, key: String, at: String, default: Double, min: Double, max: Double, required: Boolean = false): Double {
            if (key !in o) { if (required) err(at + key, "is missing (a number from ${Json.number(min)} to ${Json.number(max)})"); return default }
            val v = o[key]
            if (v !is Double || v.isNaN() || v < min || v > max) {
                err(at + key, "must be a number from ${Json.number(min)} to ${Json.number(max)} (found ${found(v)})")
                return if (v is Double && !v.isNaN()) v.coerceIn(min, max) else default
            }
            return v
        }

        fun int(o: Map<String, Any?>, key: String, at: String, default: Int, min: Int, max: Int, required: Boolean = false): Int {
            if (key !in o) { if (required) err(at + key, "is missing (a whole number from $min to $max)"); return default }
            val v = o[key]
            if (v !is Double || v != Math.rint(v) || v < min || v > max) {
                err(at + key, "must be a whole number from $min to $max (found ${found(v)})")
                return if (v is Double && !v.isNaN()) Math.round(v).toInt().coerceIn(min, max) else default
            }
            return v.toInt()
        }

        fun text(o: Map<String, Any?>, key: String, at: String, default: String, required: Boolean = false): String {
            if (key !in o) { if (required) err(at + key, "is missing (a text)"); return default }
            val v = o[key]
            if (v !is String) { err(at + key, "must be a text in \"quotes\" (found ${found(v)})"); return default }
            return v
        }

        fun bool(o: Map<String, Any?>, key: String, at: String, default: Boolean): Boolean {
            if (key !in o) return default
            val v = o[key]
            if (v !is Boolean) { err(at + key, "must be true or false (found ${found(v)})"); return default }
            return v
        }

        @Suppress("UNCHECKED_CAST")
        fun obj(o: Map<String, Any?>, key: String, at: String): Map<String, Any?>? {
            if (key !in o) return null
            val v = o[key]
            if (v !is Map<*, *>) { err(at + key, "must be an object in { } (found ${found(v)})"); return null }
            return v as Map<String, Any?>
        }

        fun list(o: Map<String, Any?>, key: String, at: String, required: Boolean = false): List<Any?>? {
            if (key !in o) { if (required) err(at + key, "is missing (a list in [ ])"); return null }
            val v = o[key]
            if (v !is List<*>) { err(at + key, "must be a list in [ ] (found ${found(v)})"); return null }
            return v
        }

        /** A list of numbers, each within [min]..[max]; one that is not is said once and set to the nearest. */
        fun numbers(o: Map<String, Any?>, key: String, at: String, min: Double, max: Double, required: Boolean = false): List<Double>? {
            val l = list(o, key, at, required) ?: return null
            var said = false
            return l.mapIndexed { n, v ->
                if (v is Double && !v.isNaN() && v >= min && v <= max) v
                else {
                    if (!said) { said = true; err("$at$key[$n]", "every value must be a number from ${Json.number(min)} to ${Json.number(max)} (found ${found(v)})") }
                    if (v is Double && !v.isNaN()) v.coerceIn(min, max) else 0.0
                }
            }
        }

        /** The keys of [o] this version does not know: kept, and said as a note (a typed-wrong key is found this way). */
        fun extra(o: Map<String, Any?>, at: String, vararg known: String): Extra {
            val rest = o.filterKeys { it !in known }
            for (k in rest.keys) problems += Problem(file, at + k, "a key this version does not know (kept as it is; check the spelling if it was meant to do something)", error = false)
            return rest
        }
    }

    /** Reads one JSON file as an object; a problem and null when it cannot be. */
    private fun readObject(folder: File, rel: String, problems: MutableList<Problem>): Map<String, Any?>? {
        val f = File(folder, rel)
        val text = try { f.readText() } catch (e: Exception) { problems += Problem(rel, "", "cannot be read (${e.message ?: e.javaClass.simpleName})"); return null }
        val v = try { Json.parse(text) } catch (e: JsonError) { problems += Problem(rel, "", "is not valid JSON: ${e.message}"); return null }
        if (v !is Map<*, *>) { problems += Problem(rel, "", "must be one object in { }"); return null }
        @Suppress("UNCHECKED_CAST")
        return v as Map<String, Any?>
    }

    private fun jsonIds(folder: File, sub: String): List<String> =
        File(folder, sub).listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".json") && !it.name.startsWith(".") }
            .map { it.name.removeSuffix(".json") }.sorted()

    fun read(folder: File): Loaded {
        val problems = ArrayList<Problem>()
        if (!File(folder, PROJECT).isFile) {
            problems += Problem(PROJECT, "", "is missing: a project is a folder with a $PROJECT in it")
            return Loaded(null, problems)
        }
        val instruments = LinkedHashMap<String, Instrument>()
        for (id in jsonIds(folder, INSTRUMENTS)) {
            val rel = "$INSTRUMENTS/$id.json"
            if (!Ids.valid(id)) { problems += Problem(rel, "", "the file's name is its id: lowercase letters, digits, - and _ only"); continue }
            val o = readObject(folder, rel, problems) ?: continue
            instrument(id, o, In(rel, problems), folder)?.let { instruments[id] = it }
        }
        val patterns = LinkedHashMap<String, Pattern>()
        for (id in jsonIds(folder, PATTERNS)) {
            val rel = "$PATTERNS/$id.json"
            if (!Ids.valid(id)) { problems += Problem(rel, "", "the file's name is its id: lowercase letters, digits, - and _ only"); continue }
            val o = readObject(folder, rel, problems) ?: continue
            patterns[id] = pattern(id, o, In(rel, problems))
        }
        val o = readObject(folder, PROJECT, problems) ?: return Loaded(null, problems)
        return Loaded(project(o, In(PROJECT, problems), instruments, patterns, folder), problems)
    }

    private fun project(o: Map<String, Any?>, r: In, instruments: Map<String, Instrument>, patterns: Map<String, Pattern>, folder: File): Project {
        val format = r.int(o, "format", "", FORMAT, 1, 1000)
        if (format > FORMAT) r.err("format", "this project was made by a later eustudio (format $format; this one reads $FORMAT): some of it may not play")
        var num = 4; var unit = 4
        r.list(o, "timeSignature", "")?.let { ts ->
            val a = ts.getOrNull(0); val b = ts.getOrNull(1)
            if (ts.size != 2 || a !is Double || b !is Double || a != Math.rint(a) || a < 1 || a > 32 || b.toInt() !in listOf(1, 2, 4, 8, 16) || b != Math.rint(b))
                r.err("timeSignature", "must be two whole numbers like [4, 4] or [6, 8]: 1 to 32 beats, of unit 1, 2, 4, 8 or 16")
            else { num = a.toInt(); unit = b.toInt() }
        }
        val master = r.obj(o, "master", "")
        val masterGain = if (master != null) r.num(master, "gain", "master.", 0.8, 0.0, 4.0) else 0.8
        val masterEffects = if (master != null) effects(master, r, "master.") else emptyList()
        val masterExtra = if (master != null) r.extra(master, "master.", "gain", "effects") else emptyMap()
        val loop = r.obj(o, "loop", "")?.let { l ->
            val from = r.num(l, "from", "loop.", 0.0, 0.0, 1e6, required = true)
            val to = r.num(l, "to", "loop.", 0.0, 0.0, 1e6, required = true)
            if (to <= from) { r.err("loop", "\"to\" must be after \"from\""); null } else LoopRange(from, to)
        }
        val tracks = ArrayList<Track>()
        r.list(o, "tracks", "", required = true)?.forEachIndexed { n, t ->
            val at = "tracks[$n]."
            if (t !is Map<*, *>) { r.err("tracks[$n]", "must be an object in { }"); return@forEachIndexed }
            @Suppress("UNCHECKED_CAST") val m = t as Map<String, Any?>
            val id = r.text(m, "id", at, "", required = true)
            if (id.isNotEmpty() && !Ids.valid(id)) r.err(at + "id", "an id is lowercase letters, digits, - and _ only (found \"$id\")")
            if (tracks.any { it.id == id } && id.isNotEmpty()) { r.err(at + "id", "two tracks have the id \"$id\""); return@forEachIndexed }
            // a track may have no instrument: it then plays only the recordings placed on it
            val instrument = r.text(m, "instrument", at, "")
            if (instrument.isNotEmpty() && instrument !in instruments)
                r.err(at + "instrument", "there is no $INSTRUMENTS/$instrument.json" + known(instruments.keys))
            if (id.isEmpty()) return@forEachIndexed
            tracks += Track(
                id = id, name = r.text(m, "name", at, id), instrument = instrument,
                gain = r.num(m, "gain", at, 1.0, 0.0, 4.0), pan = r.num(m, "pan", at, 0.0, -1.0, 1.0),
                mute = r.bool(m, "mute", at, false), solo = r.bool(m, "solo", at, false),
                extra = r.extra(m, at, "id", "name", "instrument", "gain", "pan", "mute", "solo", "effects"),
                effects = effects(m, r, at),
            )
        }
        if (tracks.size > MAX_TRACKS) r.err("tracks", "at most $MAX_TRACKS tracks play (found ${tracks.size})")
        val arrangement = ArrayList<Placement>()
        r.list(o, "arrangement", "")?.forEachIndexed { n, p ->
            val at = "arrangement[$n]."
            if (p !is Map<*, *>) { r.err("arrangement[$n]", "must be an object in { }"); return@forEachIndexed }
            @Suppress("UNCHECKED_CAST") val m = p as Map<String, Any?>
            val track = r.text(m, "track", at, "", required = true)
            val pattern = r.text(m, "pattern", at, "", required = true)
            if (track.isNotEmpty() && tracks.none { it.id == track }) r.err(at + "track", "there is no track with the id \"$track\"" + known(tracks.map { it.id }))
            if (pattern.isNotEmpty() && pattern !in patterns) r.err(at + "pattern", "there is no $PATTERNS/$pattern.json" + known(patterns.keys))
            if (track.isEmpty() || pattern.isEmpty()) return@forEachIndexed
            arrangement += Placement(
                track = track, pattern = pattern,
                at = r.num(m, "at", at, 0.0, 0.0, 1e6, required = true),
                length = if ("length" in m) r.num(m, "length", at, 4.0, 0.001, 1e6) else null,
                extra = r.extra(m, at, "track", "pattern", "at", "length"),
            )
        }
        val clips = ArrayList<Clip>()
        r.list(o, "clips", "")?.forEachIndexed { n, c ->
            val at = "clips[$n]."
            if (c !is Map<*, *>) { r.err("clips[$n]", "must be an object in { }"); return@forEachIndexed }
            @Suppress("UNCHECKED_CAST") val m = c as Map<String, Any?>
            val track = r.text(m, "track", at, "", required = true)
            val file = r.text(m, "file", at, "", required = true)
            if (track.isNotEmpty() && tracks.none { it.id == track }) r.err(at + "track", "there is no track with the id \"$track\"" + known(tracks.map { it.id }))
            val start = r.num(m, "start", at, 0.0, 0.0, 36000.0)
            // how long the recording is, when it can be read: what "length" is checked against, and what it is when not written
            var whole: Double? = null
            if (file.isNotEmpty()) {
                val f = sampleFile(folder, file)
                if (f == null) r.err(at + "file", "must be a path inside the project folder, like \"$SAMPLES/take.wav\" (found \"$file\")")
                else if (!f.isFile) r.err(at + "file", "there is no file $file")
                else try { whole = Samples.load(f).seconds } catch (e: Exception) { r.err(at + "file", "$file cannot be read: ${e.message}") }
            }
            val rest = whole?.let { it - start }
            if (rest != null && rest <= 0.0) r.err(at + "start", "is past the end of the recording (${Json.number(round3(whole!!))} s long)")
            var length = if ("length" in m) r.num(m, "length", at, 1.0, 0.001, 36000.0) else rest?.let { round3(it) } ?: 0.0
            if (rest != null && rest > 0.0 && length > rest + 0.0015) {
                r.err(at + "length", "is more than is left of the recording after \"start\" (${Json.number(round3(rest))} s)")
                length = round3(rest)
            }
            if ("length" !in m && whole == null && file.isNotEmpty()) r.err(at + "length", "is missing, and the recording cannot be read to find it")
            if (track.isEmpty() || file.isEmpty()) return@forEachIndexed
            clips += Clip(
                track = track, file = file, at = r.num(m, "at", at, 0.0, 0.0, 1e6, required = true), start = start, length = maxOf(0.0, length),
                gain = r.num(m, "gain", at, 1.0, 0.0, 4.0), extra = r.extra(m, at, "track", "file", "at", "start", "length", "gain"),
            )
        }
        val extra = LinkedHashMap(r.extra(o, "", "format", "name", "tempo", "timeSignature", "key", "master", "loop", "tracks", "arrangement", "clips"))
        // what an unknown key under "master" said is kept with the rest, under a name of its own
        if (masterExtra.isNotEmpty()) extra[MASTER_EXTRA] = masterExtra
        return Project(
            name = r.text(o, "name", "", ""),
            tempo = r.num(o, "tempo", "", 120.0, 20.0, 400.0, required = true),
            beatsPerBar = num, beatUnit = unit,
            key = if ("key" in o && o["key"] != null) r.text(o, "key", "", "").ifEmpty { null } else null,
            masterGain = masterGain, loop = loop, tracks = tracks, arrangement = arrangement, extra = extra,
            instruments = instruments, patterns = patterns, masterEffects = masterEffects, clips = clips,
        )
    }

    /** The `"effects"` list of a track or of the master ([at] says which, for the problems): each effect by its `"type"`. */
    private fun effects(o: Map<String, Any?>, r: In, at: String): List<Effect> {
        val out = ArrayList<Effect>()
        r.list(o, "effects", at)?.forEachIndexed { n, v ->
            val here = "${at}effects[$n]."
            if (v !is Map<*, *>) { r.err("${at}effects[$n]", "must be an object in { }"); return@forEachIndexed }
            @Suppress("UNCHECKED_CAST") val m = v as Map<String, Any?>
            val type = r.text(m, "type", here, "", required = true)
            val on = r.bool(m, "on", here, true)
            out += when (type) {
                "filter" -> {
                    val mode = r.text(m, "mode", here, "lowpass")
                    if (mode != "lowpass" && mode != "highpass") r.err(here + "mode", "must be \"lowpass\" or \"highpass\" (found \"$mode\")")
                    FilterEffect(mode == "highpass", r.num(m, "cutoff", here, 1200.0, 20.0, 20000.0, required = true), r.num(m, "resonance", here, 0.0, 0.0, 1.0), on,
                        r.extra(m, here, "type", "on", "mode", "cutoff", "resonance"))
                }
                "delay" -> DelayEffect(
                    time = r.num(m, "time", here, 0.3, DelayEffect.MIN_TIME, DelayEffect.MAX_TIME),
                    beats = if ("beats" in m && m["beats"] != null) r.num(m, "beats", here, 1.0, 0.01, 16.0) else null,
                    feedback = r.num(m, "feedback", here, 0.35, 0.0, DelayEffect.MAX_FEEDBACK), mix = r.num(m, "mix", here, 0.3, 0.0, 1.0), on = on,
                    extra = r.extra(m, here, "type", "on", "time", "beats", "feedback", "mix"),
                )
                "reverb" -> ReverbEffect(r.num(m, "size", here, 0.5, 0.0, 1.0), r.num(m, "damp", here, 0.5, 0.0, 1.0), r.num(m, "mix", here, 0.25, 0.0, 1.0), on,
                    r.extra(m, here, "type", "on", "size", "damp", "mix"))
                "compressor" -> CompressorEffect(
                    threshold = r.num(m, "threshold", here, 0.25, 0.001, 1.0), ratio = r.num(m, "ratio", here, 4.0, 1.0, 20.0),
                    attack = r.num(m, "attack", here, 0.01, 0.0001, 1.0), release = r.num(m, "release", here, 0.15, 0.001, 5.0),
                    gain = r.num(m, "gain", here, 1.0, 0.0, 4.0), on = on,
                    extra = r.extra(m, here, "type", "on", "threshold", "ratio", "attack", "release", "gain"),
                )
                "limiter" -> LimiterEffect(r.num(m, "ceiling", here, 0.9, 0.01, 1.0), r.num(m, "release", here, 0.1, 0.001, 5.0), on,
                    r.extra(m, here, "type", "on", "ceiling", "release"))
                // no type that can be read: said above, and kept as it is like any other this version cannot play
                "" -> UnknownEffect("", m)
                else -> {
                    r.err(here + "type", "must be one of ${Effect.TYPES.joinToString(", ") { "\"$it\"" }} (found \"$type\"); it is kept as written and not played")
                    UnknownEffect(type, m.filterKeys { it != "type" })
                }
            }
        }
        return out
    }

    /** Where the unknown keys of "master" ride inside [Project.extra] (never written under this name). */
    private const val MASTER_EXTRA = "\u0000master"

    private fun known(ids: Collection<String>): String =
        if (ids.isEmpty()) " (there are none yet)" else " (there are: ${ids.joinToString(", ")})"

    private fun envelope(o: Map<String, Any?>, r: In, default: Envelope): Envelope {
        val e = r.obj(o, "envelope", "") ?: return default
        return Envelope(
            attack = r.num(e, "attack", "envelope.", default.attack, 0.0, 30.0),
            decay = r.num(e, "decay", "envelope.", default.decay, 0.0, 30.0),
            sustain = r.num(e, "sustain", "envelope.", default.sustain, 0.0, 1.0),
            release = r.num(e, "release", "envelope.", default.release, 0.0, 30.0),
            extra = r.extra(e, "envelope.", "attack", "decay", "sustain", "release"),
        )
    }

    private fun instrument(id: String, o: Map<String, Any?>, r: In, folder: File): Instrument? {
        val type = r.text(o, "type", "", "", required = true)
        val name = r.text(o, "name", "", id)
        val gain = r.num(o, "gain", "", 0.5, 0.0, 4.0)
        val pan = r.num(o, "pan", "", 0.0, -1.0, 1.0)
        return when (type) {
            "wave" -> {
                var wave = r.numbers(o, "wave", "", -1.0, 1.0, required = true) ?: List(MIN_WAVE) { 0.0 }
                if (wave.size < MIN_WAVE) { r.err("wave", "a wave is at least $MIN_WAVE values (found ${wave.size})"); wave = List(MIN_WAVE) { 0.0 } }
                if (wave.size > MAX_WAVE) { r.err("wave", "a wave is at most $MAX_WAVE values (found ${wave.size})"); wave = wave.take(MAX_WAVE) }
                val drawn = r.obj(o, "drawnEnvelope", "")?.let { d ->
                    val points = r.numbers(d, "points", "drawnEnvelope.", 0.0, 1.0, required = true).orEmpty()
                    if (points.isEmpty()) { if ("points" in d) r.err("drawnEnvelope.points", "needs at least one value"); null }
                    else DrawnEnvelope(r.num(d, "seconds", "drawnEnvelope.", 1.0, 0.001, 60.0, required = true), points.take(MAX_WAVE),
                        r.extra(d, "drawnEnvelope.", "seconds", "points"))
                }
                val filter = r.obj(o, "filter", "")?.let { f ->
                    Filter(r.num(f, "cutoff", "filter.", 2000.0, 20.0, 20000.0, required = true), r.num(f, "resonance", "filter.", 0.0, 0.0, 1.0),
                        r.extra(f, "filter.", "cutoff", "resonance"))
                }
                WaveInstrument(id, name, wave, envelope(o, r, Envelope()), drawn, filter, gain, pan,
                    r.extra(o, "", "type", "name", "wave", "envelope", "drawnEnvelope", "filter", "gain", "pan"))
            }
            "sampler" -> {
                val sample = r.text(o, "sample", "", "", required = true)
                val start = r.num(o, "start", "", 0.0, 0.0, 36000.0)
                val end = if ("end" in o && o["end"] != null) r.num(o, "end", "", 0.0, 0.0, 36000.0) else null
                if (end != null && end <= start) r.err("end", "must be after \"start\"")
                if (sample.isNotEmpty()) {
                    val f = sampleFile(folder, sample)
                    if (f == null) r.err("sample", "must be a path inside the project folder, like \"$SAMPLES/take.wav\" (found \"$sample\")")
                    else if (!f.isFile) r.err("sample", "there is no file $sample")
                    else try {
                        val w = Samples.load(f)
                        if (start >= w.seconds) r.err("start", "is past the end of the recording (${Json.number(round3(w.seconds))} s long)")
                    } catch (e: Exception) { r.err("sample", "$sample cannot be read: ${e.message}") }
                }
                SamplerInstrument(id, name, sample, r.int(o, "rootPitch", "", 60, 0, 127), start, end?.takeIf { it > start }, r.bool(o, "loop", "", false),
                    envelope(o, r, SamplerInstrument("", "", "").envelope), gain, pan,
                    r.extra(o, "", "type", "name", "sample", "rootPitch", "start", "end", "loop", "envelope", "gain", "pan"))
            }
            "drums" -> {
                val pieces = ArrayList<DrumPiece>()
                r.list(o, "pieces", "", required = true)?.forEachIndexed { n, p ->
                    val at = "pieces[$n]."
                    if (p !is Map<*, *>) { r.err("pieces[$n]", "must be an object in { }"); return@forEachIndexed }
                    @Suppress("UNCHECKED_CAST") val m = p as Map<String, Any?>
                    val pitch = r.int(m, "pitch", at, 36, 0, 127, required = true)
                    if (pieces.any { it.pitch == pitch }) { r.err(at + "pitch", "two pieces answer to the pitch $pitch"); return@forEachIndexed }
                    pieces += DrumPiece(
                        pitch = pitch, name = r.text(m, "name", at, Pitch.name(pitch)),
                        tune = r.num(m, "tune", at, 60.0, 20.0, 12000.0), sweep = r.num(m, "sweep", at, 0.0, 0.0, 16.0),
                        noise = r.num(m, "noise", at, 0.0, 0.0, 1.0), colour = r.num(m, "colour", at, 1000.0, 20.0, 16000.0),
                        decay = r.num(m, "decay", at, 0.3, 0.005, 10.0), gain = r.num(m, "gain", at, 1.0, 0.0, 4.0),
                        extra = r.extra(m, at, "pitch", "name", "tune", "sweep", "noise", "colour", "decay", "gain"),
                    )
                }
                DrumInstrument(id, name, pieces, gain, pan, r.extra(o, "", "type", "name", "pieces", "gain", "pan"))
            }
            "" -> null
            else -> { r.err("type", "must be \"wave\", \"sampler\" or \"drums\" (found \"$type\")"); null }
        }
    }

    private fun pattern(id: String, o: Map<String, Any?>, r: In): Pattern {
        val length = r.num(o, "length", "", 4.0, 0.25, 1e5, required = true)
        val notes = ArrayList<Note>()
        r.list(o, "notes", "", required = true)?.forEachIndexed { n, v ->
            val at = "notes[$n]."
            if (v !is Map<*, *>) { r.err("notes[$n]", "must be an object in { }"); return@forEachIndexed }
            @Suppress("UNCHECKED_CAST") val m = v as Map<String, Any?>
            val start = r.num(m, "start", at, 0.0, 0.0, 1e5, required = true)
            if (start >= length) r.err(at + "start", "is at or past the pattern's length (${Json.number(length)} beats), so it never plays")
            notes += Note(
                start = start, length = r.num(m, "length", at, 1.0, 0.001, 1e5, required = true),
                pitch = r.int(m, "pitch", at, 60, 0, 127, required = true), velocity = r.num(m, "velocity", at, 0.8, 0.0, 1.0),
                extra = r.extra(m, at, "start", "length", "pitch", "velocity"),
            )
        }
        val heard = ArrayList<HeardNote>()
        r.list(o, "heard", "")?.forEachIndexed { n, v ->
            val at = "heard[$n]."
            if (v !is Map<*, *>) { r.err("heard[$n]", "must be an object in { }"); return@forEachIndexed }
            @Suppress("UNCHECKED_CAST") val m = v as Map<String, Any?>
            heard += HeardNote(r.num(m, "start", at, 0.0, -1e5, 1e5), r.num(m, "length", at, 0.0, 0.0, 1e5), r.num(m, "pitch", at, 60.0, 0.0, 127.0))
        }
        return Pattern(id, r.text(o, "name", "", id), length, notes, heard, r.extra(o, "", "name", "length", "notes", "heard"))
    }

    /** The file a sampler's "sample" names, or null when the path would leave the project folder. */
    fun sampleFile(folder: File, sample: String): File? {
        if (sample.isBlank() || sample.startsWith("/") || sample.contains("\\") || sample.split('/').any { it == ".." || it.isEmpty() }) return null
        return File(folder, sample)
    }

    private fun round3(d: Double) = Math.round(d * 1000.0) / 1000.0

    // ── writing ──────────────────────────────────────────────────────────

    private fun MutableMap<String, Any?>.more(extra: Extra) { for ((k, v) in extra) if (!k.startsWith("\u0000") && k !in this) put(k, v) }

    private fun envelopeJson(e: Envelope) = LinkedHashMap<String, Any?>().apply {
        put("attack", e.attack); put("decay", e.decay); put("sustain", e.sustain); put("release", e.release); more(e.extra)
    }

    private fun effectsJson(list: List<Effect>): List<Map<String, Any?>> = list.map { e ->
        LinkedHashMap<String, Any?>().apply {
            if (e !is UnknownEffect || e.kind.isNotEmpty()) put("type", e.type)
            if (e !is UnknownEffect) put("on", e.on)
            when (e) {
                is FilterEffect -> { put("mode", if (e.high) "highpass" else "lowpass"); put("cutoff", e.cutoff); put("resonance", e.resonance) }
                is DelayEffect -> { put("time", e.time); if (e.beats != null) put("beats", e.beats); put("feedback", e.feedback); put("mix", e.mix) }
                is ReverbEffect -> { put("size", e.size); put("damp", e.damp); put("mix", e.mix) }
                is CompressorEffect -> { put("threshold", e.threshold); put("ratio", e.ratio); put("attack", e.attack); put("release", e.release); put("gain", e.gain) }
                is LimiterEffect -> { put("ceiling", e.ceiling); put("release", e.release) }
                is UnknownEffect -> {}
            }
            more(e.extra)
        }
    }

    fun projectJson(p: Project): String = Json.write(LinkedHashMap<String, Any?>().apply {
        put("format", FORMAT)
        put("name", p.name)
        put("tempo", p.tempo)
        put("timeSignature", listOf(p.beatsPerBar, p.beatUnit))
        if (p.key != null) put("key", p.key)
        @Suppress("UNCHECKED_CAST")
        put("master", LinkedHashMap<String, Any?>().apply {
            put("gain", p.masterGain)
            // written only when there are some: a project without effects is the file it always was
            if (p.masterEffects.isNotEmpty()) put("effects", effectsJson(p.masterEffects))
            (p.extra[MASTER_EXTRA] as? Map<String, Any?>)?.let { more(it) }
        })
        if (p.loop != null) put("loop", linkedMapOf("from" to p.loop.from, "to" to p.loop.to))
        put("tracks", p.tracks.map { t ->
            LinkedHashMap<String, Any?>().apply {
                put("id", t.id); put("name", t.name)
                if (t.instrument.isNotEmpty()) put("instrument", t.instrument)
                put("gain", t.gain); put("pan", t.pan); put("mute", t.mute); put("solo", t.solo)
                if (t.effects.isNotEmpty()) put("effects", effectsJson(t.effects))
                more(t.extra)
            }
        })
        put("arrangement", p.arrangement.sortedWith(compareBy({ a -> p.tracks.indexOfFirst { it.id == a.track } }, { it.at })).map { a ->
            LinkedHashMap<String, Any?>().apply {
                put("track", a.track); put("pattern", a.pattern); put("at", a.at)
                if (a.length != null) put("length", a.length); more(a.extra)
            }
        })
        // written only when there are some: a project without recordings on its timeline is the file it always was
        if (p.clips.isNotEmpty()) put("clips", p.clips.sortedWith(compareBy({ c -> p.tracks.indexOfFirst { it.id == c.track } }, { it.at })).map { c ->
            LinkedHashMap<String, Any?>().apply {
                put("track", c.track); put("file", c.file); put("at", c.at); put("start", c.start); put("length", c.length); put("gain", c.gain); more(c.extra)
            }
        })
        more(p.extra)
    })

    fun instrumentJson(i: Instrument): String = Json.write(LinkedHashMap<String, Any?>().apply {
        when (i) {
            is WaveInstrument -> {
                put("type", "wave"); put("name", i.name); put("gain", i.gain); put("pan", i.pan)
                put("envelope", envelopeJson(i.envelope))
                if (i.filter != null) put("filter", LinkedHashMap<String, Any?>().apply { put("cutoff", i.filter.cutoff); put("resonance", i.filter.resonance); more(i.filter.extra) })
                if (i.drawnEnvelope != null) put("drawnEnvelope", LinkedHashMap<String, Any?>().apply {
                    put("seconds", i.drawnEnvelope.seconds); put("points", i.drawnEnvelope.points); more(i.drawnEnvelope.extra)
                })
                put("wave", i.wave)
            }
            is SamplerInstrument -> {
                put("type", "sampler"); put("name", i.name); put("gain", i.gain); put("pan", i.pan)
                put("sample", i.sample); put("rootPitch", i.rootPitch); put("start", i.start)
                if (i.end != null) put("end", i.end)
                put("loop", i.loop); put("envelope", envelopeJson(i.envelope))
            }
            is DrumInstrument -> {
                put("type", "drums"); put("name", i.name); put("gain", i.gain); put("pan", i.pan)
                put("pieces", i.pieces.map { d ->
                    LinkedHashMap<String, Any?>().apply {
                        put("pitch", d.pitch); put("name", d.name); put("tune", d.tune); put("sweep", d.sweep)
                        put("noise", d.noise); put("colour", d.colour); put("decay", d.decay); put("gain", d.gain); more(d.extra)
                    }
                })
            }
        }
        more(i.extra)
    })

    fun patternJson(p: Pattern): String = Json.write(LinkedHashMap<String, Any?>().apply {
        put("name", p.name)
        put("length", p.length)
        put("notes", p.notes.sortedWith(compareBy({ it.start }, { it.pitch })).map { n ->
            LinkedHashMap<String, Any?>().apply { put("start", n.start); put("length", n.length); put("pitch", n.pitch); put("velocity", n.velocity); more(n.extra) }
        })
        if (p.heard.isNotEmpty()) put("heard", p.heard.map { h -> linkedMapOf("start" to h.start, "length" to h.length, "pitch" to h.pitch) })
        more(p.extra)
    })

    /**
     * Writes [project] into [folder]: only the files whose text differs from
     * what is there. An instrument or pattern that was in [previous] and is
     * gone from [project] has its file removed; a file the editor never knew
     * is never touched. Returns the paths written or removed.
     */
    fun write(folder: File, project: Project, previous: Project? = null): List<String> {
        val changed = ArrayList<String>()
        fun put(rel: String, text: String) {
            val f = File(folder, rel)
            if (f.isFile && runCatching { f.readText() }.getOrNull() == text) return
            SafeFile.writeText(f, text)
            changed += rel
        }
        // the pieces first and project.json last: a reader arriving in between finds nothing named that is not there yet
        for (i in project.instruments.values) put("$INSTRUMENTS/${i.id}.json", instrumentJson(i))
        for (p in project.patterns.values) put("$PATTERNS/${p.id}.json", patternJson(p))
        put(PROJECT, projectJson(project))
        if (previous != null) {
            for (id in previous.instruments.keys - project.instruments.keys) "$INSTRUMENTS/$id.json".let { if (File(folder, it).delete()) changed += it }
            for (id in previous.patterns.keys - project.patterns.keys) "$PATTERNS/$id.json".let { if (File(folder, it).delete()) changed += it }
        }
        return changed
    }

    /** Lays the format's description in the project folder, where a helper opened there finds it. Nothing when it is already the same. */
    fun layFormatDoc(folder: File) {
        val text = ProjectFiles::class.java.getResourceAsStream("/eustudio/$FORMAT_DOC")?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return
        val f = File(folder, FORMAT_DOC)
        if (f.isFile && runCatching { f.readText() }.getOrNull() == text) return
        runCatching { SafeFile.writeText(f, text) }
    }

    /**
     * What the folder holds now, as one text that changes when any file of the
     * project does (names, sizes, times). A watcher compares two of these.
     */
    fun stamp(folder: File): String {
        val b = StringBuilder()
        fun one(f: File, rel: String) { b.append(rel).append(' ').append(f.length()).append(' ').append(f.lastModified()).append('\n') }
        File(folder, PROJECT).let { if (it.isFile) one(it, PROJECT) }
        for (sub in listOf(INSTRUMENTS, PATTERNS, SAMPLES)) {
            File(folder, sub).listFiles().orEmpty().filter { it.isFile && !it.name.startsWith(".") }.sortedBy { it.name }.forEach { one(it, "$sub/${it.name}") }
        }
        return b.toString()
    }
}

/**
 * Recordings, read once: a sample is decoded when first asked for and kept
 * until its file changes (its size or time), so reloading a project after a
 * small edit does not read every recording again.
 */
object Samples {
    private class Kept(val length: Long, val modified: Long, val data: WavData)
    private val kept = HashMap<String, Kept>()

    @Synchronized
    fun load(file: File): WavData {
        val key = file.absolutePath
        val k = kept[key]
        if (k != null && k.length == file.length() && k.modified == file.lastModified()) return k.data
        val data = Wav.read(file)
        kept[key] = Kept(file.length(), file.lastModified(), data)
        return data
    }
}

/**
 * TWO HANDS ON ONE PROJECT. The editor holds [mine]; the files, which a
 * helper may have changed since the editor last read or wrote them ([base]),
 * now say [theirs]. Piece by piece (each instrument, each pattern, each of
 * project.json's own values): what the editor changed since [base] is the
 * editor's; everything else is what the files say now. So saving a moved
 * note never puts back an old copy of a pattern the helper has just
 * rewritten; only when both changed the very same piece does the editor's
 * edit, the one just made by hand, win.
 */
object Merge {
    private fun <T> pick(base: T, theirs: T, mine: T): T = if (mine != base) mine else theirs

    private fun <T : Any> pieces(base: Map<String, T>, theirs: Map<String, T>, mine: Map<String, T>): Map<String, T> {
        val out = LinkedHashMap<String, T>()
        for (id in (theirs.keys + mine.keys).sorted()) pick(base[id], theirs[id], mine[id])?.let { out[id] = it }
        return out
    }

    fun three(base: Project, theirs: Project, mine: Project): Project = Project(
        name = pick(base.name, theirs.name, mine.name),
        tempo = pick(base.tempo, theirs.tempo, mine.tempo),
        beatsPerBar = pick(base.beatsPerBar, theirs.beatsPerBar, mine.beatsPerBar),
        beatUnit = pick(base.beatUnit, theirs.beatUnit, mine.beatUnit),
        key = pick(base.key, theirs.key, mine.key),
        masterGain = pick(base.masterGain, theirs.masterGain, mine.masterGain),
        loop = pick(base.loop, theirs.loop, mine.loop),
        tracks = pick(base.tracks, theirs.tracks, mine.tracks),
        arrangement = pick(base.arrangement, theirs.arrangement, mine.arrangement),
        extra = pick(base.extra, theirs.extra, mine.extra),
        instruments = pieces(base.instruments, theirs.instruments, mine.instruments),
        patterns = pieces(base.patterns, theirs.patterns, mine.patterns),
        masterEffects = pick(base.masterEffects, theirs.masterEffects, mine.masterEffects),
        clips = pick(base.clips, theirs.clips, mine.clips),
    )
}
