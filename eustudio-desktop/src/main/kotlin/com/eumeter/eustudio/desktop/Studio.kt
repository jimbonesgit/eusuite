package com.eumeter.eustudio.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.common.SafeFile
import com.eumeter.desk.XdgPaths
import com.eumeter.eustudio.Describe
import com.eumeter.eustudio.DrumInstrument
import com.eumeter.eustudio.Engine
import com.eumeter.eustudio.Heard
import com.eumeter.eustudio.Hum
import com.eumeter.eustudio.Ids
import com.eumeter.eustudio.Instrument
import com.eumeter.eustudio.LoopRange
import com.eumeter.eustudio.Merge
import com.eumeter.eustudio.Note
import com.eumeter.eustudio.NoteTake
import com.eumeter.eustudio.Pattern
import com.eumeter.eustudio.Placement
import com.eumeter.eustudio.Problem
import com.eumeter.eustudio.Project
import com.eumeter.eustudio.ProjectFiles
import com.eumeter.eustudio.SamplerInstrument
import com.eumeter.eustudio.Score
import com.eumeter.eustudio.SoundBank
import com.eumeter.eustudio.Starter
import com.eumeter.eustudio.Tap
import com.eumeter.eustudio.Track
import com.eumeter.eustudio.Wav
import com.eumeter.eustudio.WaveInstrument
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * THE OPEN PROJECT AND EVERYTHING DONE TO IT. One rule holds it together:
 * THE FILES ARE THE PROJECT. Every edit made in the window is written to the
 * folder at once (at the end of a drag, not at each step of it), and whatever
 * changes in the folder is read back, so the window and a helper working on
 * the files are always looking at the same thing.
 *
 * All of this runs on the window's thread, except that notes may arrive from
 * a MIDI device's thread ([noteOn], [noteOff]): those touch only the engine
 * and the take being recorded.
 */
class Studio(
    private val scope: CoroutineScope,
    /** For the tests: no sound card, no MIDI, nothing kept in the person's settings. */
    private val quiet: Boolean = false,
) {
    val engine = Engine()
    private val bank = SoundBank()
    val audio = AudioOut(engine)
    val mic = Mic(engine.sampleRate)
    val midi = MidiIn { pitch, velocity, down -> if (down) noteOn(pitch, velocity) else noteOff(pitch) }

    var folder by mutableStateOf<File?>(null)
        private set
    var project by mutableStateOf<Project?>(null)
        private set
    /** What is wrong in the files as last read. */
    var problems by mutableStateOf<List<Problem>>(emptyList())
        private set
    /** The one quiet line at the foot of the window. */
    var line by mutableStateOf("")
    var trackId by mutableStateOf<String?>(null)
    var patternId by mutableStateOf<String?>(null)
    /** The block chosen on the timeline. */
    var placed by mutableStateOf<Placement?>(null)
    /** The grid notes are set on, in beats. */
    var grid by mutableStateOf(0.25)
    var octave by mutableStateOf(4)
    var looping by mutableStateOf(false)
    /** What is played by hand while the transport runs goes into the chosen pattern. */
    var armed by mutableStateOf(false)
    var playing by mutableStateOf(false)
        private set
    var beat by mutableStateOf(0.0)
        private set
    /** A text field has the keys: letters are letters, not piano keys. */
    var typing by mutableStateOf(false)
    var midiNames by mutableStateOf<List<String>?>(null)
        private set
    var canUndo by mutableStateOf(false)
        private set

    /** The files as this window last read or wrote them: what a later change on disk is compared with. */
    private var saved: Project? = null
    @Volatile private var stamp = ""
    /** The project as it was when the drag in progress began. */
    private var before: Project? = null
    private val history = ArrayDeque<Project>()

    val track: Track? get() = project?.track(trackId)
    val pattern: Pattern? get() = project?.patterns?.get(patternId)
    val instrument: Instrument? get() = track?.let { project?.instruments?.get(it.instrument) }

    init {
        // THE WATCHER: twice a second, has anything of the project's changed on disk? (Names, sizes and times of a
        // handful of small files: cheaper and plainer than the system's change notices, and it sees a file replaced whole.)
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(500)
                val dir = folder ?: continue
                if (ProjectFiles.stamp(dir) != stamp) withContext(Dispatchers.Main) { diskChanged() }
            }
        }
    }

    // ── opening ──────────────────────────────────────────────────────────

    private val prefsFile = File(XdgPaths.config, "eustudio/eustudio.properties")

    /** The folder open last time, when it still holds a project. */
    fun lastFolder(): File? = if (quiet) null else SafeFile.readProperties(prefsFile).getProperty("last")?.let(::File)?.takeIf { File(it, ProjectFiles.PROJECT).isFile }

    /** Where new projects go unless the person chooses elsewhere: a visible folder of their own. */
    val home: File get() = File(System.getProperty("user.home"), "Music").let { if (it.isDirectory) File(it, "eustudio") else File(System.getProperty("user.home"), "eustudio") }

    fun open(dir: File) {
        val loaded = ProjectFiles.read(dir)
        val p = loaded.project
        if (p == null) { line = loaded.errors.firstOrNull()?.toString() ?: "${dir.path} is not a project"; return }
        engine.stop(); engine.allNotesOff(); engine.seekBeats(0.0)
        folder = dir; project = p; saved = p; problems = loaded.errors
        history.clear(); canUndo = false; before = null
        trackId = p.tracks.firstOrNull()?.id
        placed = null
        patternId = p.arrangement.firstOrNull { it.track == trackId }?.pattern ?: p.patterns.keys.firstOrNull()
        engine.setScore(Score.build(p, dir, engine.sampleRate, bank))
        ProjectFiles.layFormatDoc(dir)
        stamp = ProjectFiles.stamp(dir)
        line = if (problems.isEmpty()) "" else wrong()
        if (quiet) return
        audio.start()
        runCatching { SafeFile.writeProperties(prefsFile, SafeFile.readProperties(prefsFile).apply { setProperty("last", dir.absolutePath) }) }
        if (midiNames == null) lookForMidi()
    }

    /** A new project named [name] in [dir] (made if need be); a folder that already holds one is opened as it is. */
    fun create(dir: File, name: String) {
        if (!File(dir, ProjectFiles.PROJECT).exists()) {
            try { ProjectFiles.write(dir, Starter.project(name)) }
            catch (e: Exception) { line = "Could not make ${dir.path}: ${e.message}"; return }
        }
        open(dir)
    }

    fun close() {
        engine.stop(); engine.allNotesOff()
        folder = null; project = null; saved = null; line = ""
    }

    fun lookForMidi() {
        scope.launch(Dispatchers.IO) {
            val names = midi.look()
            withContext(Dispatchers.Main) { midiNames = names }
        }
    }

    private fun wrong(): String = "${problems.size} ${if (problems.size == 1) "problem" else "problems"} in the files: ${problems.first()}"

    // ── editing ──────────────────────────────────────────────────────────

    /**
     * Changes the project. With [save] it is written at once; a drag passes
     * false at each step (the sound follows, the files wait) and calls
     * [commit] when the pointer lets go.
     */
    fun edit(save: Boolean = true, change: (Project) -> Project) {
        val old = project ?: return
        val new = change(old)
        if (new != old) {
            if (before == null) before = old
            project = new
            engine.setScore(Score.build(new, folder, engine.sampleRate, bank))
        }
        if (save) commit()
    }

    fun commit() {
        val dir = folder ?: return
        var p = project ?: return
        val was = before
        before = null
        if (was == null || was == p) return
        history.addLast(was)
        while (history.size > 200) history.removeFirst()
        canUndo = true
        // the line said what the last act was; a new act makes it old
        if (line == "Undone") line = ""
        try {
            // the files changed while this edit was being made: both are kept, piece by piece (Merge)
            val base = saved
            if (base != null && ProjectFiles.stamp(dir) != stamp) {
                val theirs = ProjectFiles.read(dir).project
                if (theirs != null && theirs != base) {
                    p = Merge.three(base, theirs, p)
                    project = p
                    engine.setScore(Score.build(p, dir, engine.sampleRate, bank))
                    line = "Changed on disk: " + (Describe.changes(base, theirs) ?: "small changes")
                }
            }
            ProjectFiles.write(dir, p, saved)
            saved = p
            stamp = ProjectFiles.stamp(dir)
        } catch (e: Exception) {
            line = "Could not save: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun undo() {
        val dir = folder ?: return
        if (before != null) commit()
        val to = history.removeLastOrNull() ?: return
        canUndo = history.isNotEmpty()
        project = to
        engine.setScore(Score.build(to, dir, engine.sampleRate, bank))
        try { ProjectFiles.write(dir, to, saved); saved = to; stamp = ProjectFiles.stamp(dir); line = "Undone" }
        catch (e: Exception) { line = "Could not save: ${e.message}" }
        keepSelection()
    }

    /** The folder's files are not what they were: read them, keep playing, say what changed. */
    private fun diskChanged() {
        val dir = folder ?: return
        val now = ProjectFiles.stamp(dir)
        // in the middle of a drag the read waits: commit takes both when the pointer lets go
        if (now == stamp || before != null) return
        val loaded = ProjectFiles.read(dir)
        stamp = now
        problems = loaded.errors
        val p = loaded.project
        if (p == null) { line = "The files changed and cannot be read: " + (problems.firstOrNull()?.toString() ?: ""); return }
        val old = project
        val said = if (old != null && old != p) Describe.changes(old, p) else null
        if (old != null && old != p) { history.addLast(old); canUndo = true }
        project = p; saved = p
        // always: a recording replaced under the same name changes the sound and nothing in the project
        engine.setScore(Score.build(p, dir, engine.sampleRate, bank))
        keepSelection()
        line = listOfNotNull(said?.let { "Changed on disk: $it" }, if (problems.isEmpty()) null else wrong()).joinToString(" · ")
            .ifEmpty { if (old != p) "Changed on disk" else line }
    }

    private fun keepSelection() {
        val p = project ?: return
        if (p.track(trackId) == null) trackId = p.tracks.firstOrNull()?.id
        if (patternId !in p.patterns) patternId = p.arrangement.firstOrNull { it.track == trackId }?.pattern ?: p.patterns.keys.firstOrNull()
        if (placed != null && placed !in p.arrangement) placed = null
    }

    // ── the transport ────────────────────────────────────────────────────

    fun play() { if (!quiet) audio.start(); engine.looping = looping; engine.play() }

    fun stop() { engine.stop(); endTake() }

    fun togglePlay() { if (engine.playing) stop() else play() }

    fun toggleLoop() { looping = !looping; engine.looping = looping }

    fun seek(beats: Double) { engine.seekBeats(beats); beat = beats }

    /** Once a frame: where the transport is, for the screen. */
    fun tick() {
        val now = engine.playing
        if (playing && !now) endTake()
        playing = now
        val b = engine.positionBeats
        if (b != beat) beat = b
    }

    // ── notes played by hand ─────────────────────────────────────────────

    /** Which track each held key is sounding on, so it is let go there even if another track was chosen meanwhile. */
    private val held = ConcurrentHashMap<Int, Int>()
    @Volatile private var take: NoteTake? = null
    private var takePattern: String? = null
    @Volatile private var takeFrom = 0.0

    fun noteOn(pitch: Int, velocity: Float = 0.8f) {
        val p = project ?: return
        val t = p.tracks.indexOfFirst { it.id == trackId }
        if (t < 0 || pitch !in 0..127) return
        held.put(pitch, t)?.let { engine.noteOff(it, pitch) }
        engine.noteOn(t, pitch, velocity)
        if (armed && engine.playing) {
            val tk = take ?: synchronized(this) {
                take ?: NoteTake().also { n ->
                    takePattern = patternId
                    // times are counted from where the chosen pattern sits on the timeline
                    takeFrom = (placed?.takeIf { it.pattern == patternId } ?: p.arrangement.firstOrNull { it.pattern == patternId && it.track == trackId })?.at ?: 0.0
                    take = n
                }
            }
            tk.noteOn(pitch, velocity.toDouble(), engine.positionBeats - takeFrom)
        }
    }

    fun noteOff(pitch: Int) {
        val t = held.remove(pitch) ?: return
        engine.noteOff(t, pitch)
        take?.noteOff(pitch, engine.positionBeats - takeFrom)
    }

    /** What was played while recording goes into its pattern, on the grid. */
    private fun endTake() {
        val tk = take ?: return
        take = null
        val id = takePattern ?: return
        val notes = tk.finish(engine.positionBeats - takeFrom)
        val pat = project?.patterns?.get(id) ?: return
        if (notes.isEmpty()) return
        val on = NoteTake.onGrid(notes, grid, pat.length)
        setPattern(pat.copy(notes = pat.notes + on))
        line = "${on.size} ${if (on.size == 1) "note" else "notes"} recorded into ${pat.name}"
    }

    // ── the pieces ───────────────────────────────────────────────────────

    fun setPattern(p: Pattern, save: Boolean = true) = edit(save) { it.copy(patterns = it.patterns + (p.id to p)) }
    fun setInstrument(i: Instrument, save: Boolean = true) = edit(save) { it.copy(instruments = it.instruments + (i.id to i)) }
    fun setTrack(t: Track, save: Boolean = true) = edit(save) { p -> p.copy(tracks = p.tracks.map { if (it.id == t.id) t else it }) }

    fun selectTrack(id: String) {
        trackId = id
        val p = project ?: return
        if (p.arrangement.none { it.track == id && it.pattern == patternId }) p.arrangement.firstOrNull { it.track == id }?.let { patternId = it.pattern }
        if (placed?.track != id) placed = null
    }

    /** Where a track's last block ends, on a bar line: where the next thing goes. */
    private fun endOf(p: Project, track: String): Double {
        val end = p.arrangement.filter { it.track == track }.maxOfOrNull { it.at + p.lengthOf(it) } ?: 0.0
        return Math.ceil(end / p.barBeats - 1e-9) * p.barBeats
    }

    /** A new track played by [make]'s instrument, with an empty one-bar pattern at the start so that notes can be written at once. */
    fun addTrack(name: String, make: (id: String) -> Instrument) {
        val p = project ?: return
        val inst = make(Ids.from(name, p.instruments.keys))
        val tid = Ids.from(name, p.tracks.map { it.id })
        val pat = Pattern(Ids.from(name, p.patterns.keys), name, p.barBeats)
        edit {
            it.copy(instruments = it.instruments + (inst.id to inst), patterns = it.patterns + (pat.id to pat),
                tracks = it.tracks + Track(tid, name, inst.id), arrangement = it.arrangement + Placement(tid, pat.id, 0.0))
        }
        trackId = tid; patternId = pat.id; placed = null
    }

    fun addWaveTrack() = addTrack(freeName("Wave")) { WaveInstrument(it, freeName("Wave"), Starter.softWave(WAVE_POINTS)) }
    fun addKitTrack() = addTrack(freeName("Kit")) { Starter.kit(it, freeName("Kit")) }

    private fun freeName(base: String): String {
        val taken = project?.tracks?.map { it.name }.orEmpty()
        if (base !in taken) return base
        var n = 2
        while ("$base $n" in taken) n++
        return "$base $n"
    }

    /** The track goes, with what was placed on it. Its instrument and patterns stay in the project (their files are not removed). */
    fun removeTrack(id: String) {
        edit { p -> p.copy(tracks = p.tracks.filter { it.id != id }, arrangement = p.arrangement.filter { it.track != id }) }
        keepSelection()
    }

    /** A new empty pattern of one bar, placed after what the chosen track already plays. */
    fun newPattern() {
        val p = project ?: return
        val t = track ?: return
        var n = p.patterns.size + 1
        while (p.patterns.values.any { it.name == "Pattern $n" }) n++
        val pat = Pattern(Ids.from("pattern-$n", p.patterns.keys), "Pattern $n", p.barBeats)
        val pl = Placement(t.id, pat.id, endOf(p, t.id))
        edit { it.copy(patterns = it.patterns + (pat.id to pat), arrangement = it.arrangement + pl) }
        patternId = pat.id; placed = pl
    }

    fun place(track: String, at: Double) {
        val id = patternId ?: return
        val pl = Placement(track, id, maxOf(0.0, at))
        edit { it.copy(arrangement = it.arrangement + pl) }
        placed = pl; trackId = track
    }

    /** The chosen pattern again on [track], after what the track already plays. */
    fun placeAtEnd(track: String) { val p = project ?: return; place(track, endOf(p, track)) }

    fun replacePlacement(old: Placement, new: Placement, save: Boolean) {
        edit(save) { p -> val k = p.arrangement.indexOf(old); if (k < 0) p else p.copy(arrangement = p.arrangement.toMutableList().also { it[k] = new }) }
        placed = new
    }

    fun removePlacement(pl: Placement) {
        edit { p -> val k = p.arrangement.indexOf(pl); if (k < 0) p else p.copy(arrangement = p.arrangement.toMutableList().also { it.removeAt(k) }) }
        if (placed == pl) placed = null
    }

    fun setLoop(range: LoopRange?) = edit { it.copy(loop = range) }

    // ── from the microphone ──────────────────────────────────────────────

    var recording by mutableStateOf(false)
        private set
    /** The last take, until something is made of it or it is let go. */
    var lastTake by mutableStateOf<FloatArray?>(null)

    fun record() { lastTake = null; tappedTempo = null; mic.start(); recording = true }

    fun stopRecording() {
        val samples = mic.stop()
        recording = false
        mic.trouble?.let { line = it }
        lastTake = samples.takeIf { it.size > engine.sampleRate / 10 }
    }

    /** The take becomes a recording in the project and an instrument that plays it, on a track of its own. */
    fun keepTake(samples: FloatArray) {
        val dir = folder ?: return
        val p = project ?: return
        if (samples.size < engine.sampleRate / 20) { line = "That take was too short to keep"; return }
        var n = 1
        while (File(dir, "${ProjectFiles.SAMPLES}/take-$n.wav").exists()) n++
        val rel = "${ProjectFiles.SAMPLES}/take-$n.wav"
        try { Wav.write(File(dir, rel), samples, 1, engine.sampleRate) } catch (e: Exception) { line = "Could not save the recording: ${e.message}"; return }
        // start where the sound starts, a hundredth of a second before the first sample of any size
        var top = 0f
        for (v in samples) top = maxOf(top, Math.abs(v))
        val first = samples.indexOfFirst { Math.abs(it) > top * 0.08f }.coerceAtLeast(0)
        val start = Math.round(maxOf(0.0, first.toDouble() / engine.sampleRate - 0.01) * 1000.0) / 1000.0
        // if it is a sung or played note, the instrument is tuned to it
        val root = runCatching { Hum.notes(samples, engine.sampleRate).maxByOrNull { it.length }?.pitch }.getOrNull()
        val name = "Take $n"
        addTrack(name) { SamplerInstrument(it, name, rel, rootPitch = root?.let { r -> Math.round(r).toInt().coerceIn(0, 127) } ?: 60, start = start) }
        line = "Kept as $rel" + (root?.let { ", tuned to ${com.eumeter.eustudio.Pitch.name(Math.round(it).toInt())}" } ?: "") + ": play it with the keys"
        if (p.tracks.isEmpty()) keepSelection()
    }

    /** What was heard goes into the chosen pattern when that is still empty, otherwise into a new one placed after it. */
    private fun land(h: Heard, name: String): Pattern? {
        val p = project ?: return null
        val t = track ?: return null
        val cur = pattern
        if (cur != null && cur.notes.isEmpty() && p.arrangement.any { it.pattern == cur.id && it.track == t.id }) {
            val filled = cur.copy(length = maxOf(cur.length, h.length), notes = h.notes, heard = h.heard)
            setPattern(filled)
            return filled
        }
        val pat = Pattern(Ids.from(name, p.patterns.keys), name, h.length, h.notes, h.heard)
        val pl = Placement(t.id, pat.id, endOf(p, t.id))
        edit { it.copy(patterns = it.patterns + (pat.id to pat), arrangement = it.arrangement + pl) }
        patternId = pat.id; placed = pl
        return pat
    }

    /** Hum to notes, for the chosen track. The listening is done away from the window's thread. */
    fun takeToNotes(samples: FloatArray) {
        val p = project ?: return
        line = "Listening…"
        scope.launch {
            val sung = withContext(Dispatchers.Default) { Hum.notes(samples, engine.sampleRate) }
            if (sung.isEmpty()) { line = "No notes were heard in that take: sing or hum one note at a time, close to the microphone"; return@launch }
            val h = Hum.toPattern(sung, p.tempo, grid, p.barBeats)
            val pat = land(h, "Hummed") ?: return@launch
            line = "${h.notes.size} ${if (h.notes.size == 1) "note" else "notes"} heard, now in ${pat.name}: " + h.notes.take(12).joinToString(" ") { com.eumeter.eustudio.Pitch.name(it.pitch) }
        }
    }

    /** The tempo the last tapped take seemed to keep, offered and not imposed. */
    var tappedTempo by mutableStateOf<Double?>(null)

    /** Tap to rhythm, for the chosen track: on a kit its first piece, otherwise middle C. */
    fun takeToRhythm(samples: FloatArray) {
        val p = project ?: return
        val pitch = (instrument as? DrumInstrument)?.pieces?.minByOrNull { it.pitch }?.pitch ?: 60
        scope.launch {
            val times = withContext(Dispatchers.Default) { Tap.onsets(samples, engine.sampleRate) }
            if (times.isEmpty()) { line = "No taps were heard in that take"; return@launch }
            val guess = Tap.tempo(times)
            // set on the grid of the beat the person was keeping, not the project's: the rhythm is what was meant, at whatever speed
            val h = Tap.toPattern(times, guess ?: p.tempo, grid, pitch, p.barBeats)
            val pat = land(h, "Tapped") ?: return@launch
            tappedTempo = guess?.let { Math.round(it).toDouble() }?.takeIf { it != p.tempo }
            line = "${times.size} ${if (times.size == 1) "tap" else "taps"} heard, now in ${pat.name}" + (guess?.let { ", tapped at about ${Math.round(it)} beats a minute" } ?: "")
        }
    }

    companion object {
        /** How many points a wave drawn in the window has. */
        const val WAVE_POINTS = 128
    }
}
