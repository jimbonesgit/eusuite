package com.eumeter.eustudio.studio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.common.SafeFile
import com.eumeter.eustudio.Act
import com.eumeter.eustudio.ActHistory
import com.eumeter.eustudio.Acts
import com.eumeter.eustudio.Arrange
import com.eumeter.eustudio.Clip
import com.eumeter.eustudio.Describe
import com.eumeter.eustudio.DrumInstrument
import com.eumeter.eustudio.Engine
import com.eumeter.eustudio.Heard
import com.eumeter.eustudio.Hearing
import com.eumeter.eustudio.Grooves
import com.eumeter.eustudio.Hum
import com.eumeter.eustudio.Ids
import com.eumeter.eustudio.Instrument
import com.eumeter.eustudio.LoopRange
import com.eumeter.eustudio.Merge
import com.eumeter.eustudio.Note
import com.eumeter.eustudio.NoteClip
import com.eumeter.eustudio.NoteEdits
import com.eumeter.eustudio.NoteTake
import com.eumeter.eustudio.Pattern
import com.eumeter.eustudio.Placement
import com.eumeter.eustudio.Problem
import com.eumeter.eustudio.Project
import com.eumeter.eustudio.ProjectFiles
import com.eumeter.eustudio.Removal
import com.eumeter.eustudio.Render
import com.eumeter.eustudio.SamplerInstrument
import com.eumeter.eustudio.Samples
import com.eumeter.eustudio.Scale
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
 * ONE STUDIO FOR THE COMPUTER AND THE PHONE (2026-12-09): this file is the
 * phone module's (eustudio/src/main/…/studio) and the desktop compiles it as
 * source; what the two do differently is behind [StudioHost].
 *
 * All of this runs on the window's thread, except that notes may arrive from
 * a MIDI device's thread ([noteOn], [noteOff]): those touch only the engine
 * and the take being recorded.
 */
class Studio(
    private val scope: CoroutineScope,
    /** What differs between the computer and the phone: the way out to the speakers, the microphone, MIDI, where things are kept, the system's choosers. */
    private val host: StudioHost,
    /** For the tests: no sound card, no MIDI, nothing kept in the person's settings. */
    private val quiet: Boolean = false,
) {
    val engine = Engine()
    private val bank = SoundBank()
    val audio: SoundOut = host.out(engine)
    val mic: MicIn = host.mic(engine.sampleRate)
    val midi: MidiDoor = host.midi { pitch, velocity, down -> if (down) noteOn(pitch, velocity) else noteOff(pitch) }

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
    /** The recording chosen on the timeline. */
    var clipChosen by mutableStateOf<Clip?>(null)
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
    var canRedo by mutableStateOf(false)
        private set
    /** Something was just taken out of the piece: what it was, said with Undo beside it ([UndoChip]) until the next act. */
    class Offer(val said: String)
    var offer by mutableStateOf<Offer?>(null)
        private set
    val offerUndo: Boolean get() = offer != null
    /** Says what was taken out, and offers it back. */
    private fun gone(said: String) { line = said; offer = Offer(said) }
    fun offerSeen() { offer = null }
    /** The note grid is what is shown: its keys (choose all, copy, paste, Delete on the chosen notes) apply. */
    var notesShown by mutableStateOf(true)
    /** The draw tool of the note grid: a drag from an empty place lays a line of notes instead of one. */
    var drawTool by mutableStateOf(false)
    /** A drawn line keeps to the notes of the project's key, when the key is one that is understood. */
    var inKey by mutableStateOf(true)

    /** The project's key as a scale, when its text names one ("A minor"). */
    val scale: Scale? get() = Scale.of(project?.key)

    /** The files as this window last read or wrote them: what a later change on disk is compared with. */
    private var saved: Project? = null
    @Volatile private var stamp = ""
    /** The project as it was when the drag in progress began. */
    private var before: Project? = null
    /** What was done here, by hand: what Undo takes back. What came from outside is never in it ([outside]). */
    private val history = ActHistory()
    /** What changed on disk while the piece was open, the last one last: taken back only when asked for by name ([putBackOutside]). */
    private val outside = ArrayDeque<Act>()
    var canPutBackOutside by mutableStateOf(false)
        private set

    val track: Track? get() = project?.track(trackId)
    val pattern: Pattern? get() = project?.patterns?.get(patternId)
    /** The chosen block, when the chosen track is one that plays it: what a page about this track shows. */
    val patternHere: Pattern? get() = pattern?.takeIf { b -> project?.arrangement?.any { it.track == trackId && it.pattern == b.id } == true }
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

    /** The folder open last time, when it still holds a project. */
    fun lastFolder(): File? = if (quiet) null else host.lastFolder()?.takeIf { File(it, ProjectFiles.PROJECT).isFile }

    /** Where new projects go unless the person chooses elsewhere. */
    val home: File get() = host.home

    fun open(dir: File) {
        val loaded = ProjectFiles.read(dir)
        val p = loaded.project
        if (p == null) { line = loaded.errors.firstOrNull()?.toString() ?: "${dir.path} is not a project"; return }
        engine.stop(); engine.allNotesOff(); engine.seekBeats(0.0)
        folder = dir; project = p; saved = p; problems = loaded.errors
        history.clear(); canUndo = false; canRedo = false; offer = null; before = null
        outside.clear(); canPutBackOutside = false; hearing = null; engine.stopListening()
        chosenNotes = emptySet(); notesShown = true
        trackId = p.tracks.firstOrNull()?.id
        placed = null; clipChosen = null
        patternId = p.arrangement.firstOrNull { it.track == trackId }?.pattern ?: p.patterns.keys.firstOrNull()
        engine.setScore(Score.build(p, dir, engine.sampleRate, bank))
        ProjectFiles.layFormatDoc(dir)
        stamp = ProjectFiles.stamp(dir)
        line = if (problems.isEmpty()) "" else wrong()
        if (quiet) return
        audio.start()
        runCatching { host.keepLast(dir) }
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

    /** A new project in [dir] started from a feel (Grooves): drums, bass, chords and an empty tune to make one's own. */
    fun createFrom(dir: File, name: String, feel: Grooves.Feel) {
        if (!File(dir, ProjectFiles.PROJECT).exists()) {
            try { ProjectFiles.write(dir, Grooves.project(feel, name)) }
            catch (e: Exception) { line = "Could not make ${dir.path}: ${e.message}"; return }
        }
        open(dir)
        // the empty tune is what is chosen: what is played or written goes there first
        project?.track("tune")?.let { selectTrack(it.id); placed = project?.arrangement?.firstOrNull { p -> p.track == it.id } }
        line = "${feel.name}: drums, bass and chords to play along with. Your tune is empty and chosen"
    }

    fun close() {
        engine.stop(); engine.allNotesOff(); engine.stopListening()
        folder = null; project = null; saved = null; line = ""; offer = null; hearing = null
        outside.clear(); canPutBackOutside = false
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
        // what was done here and nothing else: what came from outside meanwhile is merged in below, and is no part of it
        history.did(Act(was, p))
        canUndo = true; canRedo = false; offer = null; tappedTempo = null
        // the line said what the last act was; a new act makes it old
        if (line == "Undone" || line == "Redone") line = ""
        try {
            // the files changed while this edit was being made: both are kept, piece by piece (Merge)
            val base = saved
            if (base != null && ProjectFiles.stamp(dir) != stamp) {
                val theirs = ProjectFiles.read(dir).project
                if (theirs != null && theirs != base) {
                    cameFromOutside(base, theirs)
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

    /**
     * The last thing done here, taken back. What came from outside since stays as it is, and where it changed the very
     * same thing that is said and left ([Acts]).
     */
    fun undo() {
        if (before != null) commit()
        // the files as they stand first: a step writes the project, and what a helper wrote since the last look must be in it
        diskChanged()
        val now = project ?: return
        val act = history.undo() ?: return
        step(Acts.apply(act.to, act.from, now), now, "Undone")
    }

    /** What was last undone, done again (Ctrl+Shift+Z, Ctrl+Y). A new act in between leaves nothing to redo. */
    fun redo() {
        if (before != null) commit()
        diskChanged()
        val now = project ?: return
        val act = history.redo() ?: return
        step(Acts.apply(act.from, act.to, now), now, "Redone")
    }

    /** The project becomes what the step made of it, and the files with it. */
    private fun step(to: Acts.Result, now: Project, said: String) {
        val dir = folder ?: return
        canUndo = history.canUndo; canRedo = history.canRedo; offer = null; tappedTempo = null
        val p = to.project
        project = p
        engine.setScore(Score.build(p, dir, engine.sampleRate, bank))
        val kept = to.kept.joinToString(", ")
        line = when {
            to.kept.isEmpty() -> said
            p == now -> "Left as it is: $kept was changed in the files since"
            else -> "$said, but $kept was changed in the files since and stays"
        }
        try { ProjectFiles.write(dir, p, saved); saved = p; stamp = ProjectFiles.stamp(dir) }
        catch (e: Exception) { line = "Could not save: ${e.message}" }
        keepSelection()
        // a track that is there again is the one looked at, as when it was added
        p.tracks.firstOrNull { now.track(it.id) == null }?.let { t -> selectTrack(t.id); placed = p.arrangement.firstOrNull { it.track == t.id } }
    }

    private fun cameFromOutside(was: Project, now: Project) {
        outside.addLast(Act(was, now))
        while (outside.size > 50) outside.removeFirst()
        canPutBackOutside = true
    }

    /** What last changed in the files from outside, put back as it was. An act like any other: Undo lets the change stand again. */
    fun putBackOutside() {
        if (before != null) commit()
        diskChanged()
        val now = project ?: return
        val act = outside.removeLastOrNull() ?: return
        canPutBackOutside = outside.isNotEmpty()
        val r = Acts.apply(act.to, act.from, now)
        edit { r.project }
        keepSelection()
        line = if (r.kept.isEmpty()) "Put back as it was before the files changed" else "Put back, but ${r.kept.joinToString(", ")} was changed since and stays"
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
        if (old != null && old != p) cameFromOutside(old, p)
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
        // the track's own next block, or none: never another track's, whose notes would be shown as this one's
        if (patternId !in p.patterns) patternId = p.arrangement.firstOrNull { it.track == trackId }?.pattern ?: p.patterns.keys.firstOrNull().takeIf { p.tracks.isEmpty() }
        if (placed != null && placed !in p.arrangement) placed = null
        if (clipChosen != null && clipChosen !in p.clips) clipChosen = null
        // of the chosen notes, those that are still there
        if (chosenNotes.isNotEmpty()) { val there = pattern?.notes?.toSet().orEmpty(); chosenNotes = chosenNotes.filterTo(LinkedHashSet()) { it in there } }
    }

    // ── the transport ────────────────────────────────────────────────────

    /** The way out to the speakers, opened if it is not (it may have gone with a headset), and the phone's sound asked for. */
    private fun wake() { if (!quiet) { audio.start(); audio.claim { if (engine.playing) stop(); stopHearing() } } }

    fun play() { wake(); stopHearing(); engine.looping = looping; engine.play(); claimed = true }

    fun stop() {
        engine.stop(); endTake()
        // a recording being made along with the piece ends with it
        if (recording && takeAt != null) stopRecording()
    }

    /** Play, or Stop while it plays. Where there is nothing to hear it says so instead of seeming broken; where something keeps it silent, that is said too. */
    fun togglePlay() {
        if (engine.playing) { stop(); return }
        val p = project ?: return
        val why = Hearing.why(p, looping)
        if (why?.nothing == true) { line = why.say; return }
        // beyond the last note there is only silence: from there Play begins again
        if (!looping && engine.positionBeats >= Hearing.lastSound(p) - 1e-6) seek(0.0)
        play()
        val say = why?.say ?: audio.hushed.takeIf { !quiet }
        if (say != null) line = say else if (line in hushes) line = ""
        if (say != null) hushes += say
    }

    /** Reasons of silence that were said: gone from the line once Play is heard again. */
    private val hushes = HashSet<String>()
    /** The phone's sound was asked for and not yet given back. */
    private var claimed = false

    // ── one sound by itself: "Hear it" ───────────────────────────────────

    /** Which "Hear it" is being heard now (its key), so that its button says Stop; null when none is. */
    var hearing by mutableStateOf<String?>(null)
        private set

    /**
     * HEAR IT: the chosen track's sound by itself, on [pitch] or on its own note, whatever the mix says of the track
     * ([Hearing.sound]). Pressed again while it sounds, it stops. Where there is nothing to hear, the line says why.
     */
    fun hear(key: String = HEAR, pitch: Int? = null) = hearThis(key) {
        val p = project ?: return@hearThis null
        Hearing.sound(p, trackId ?: "", folder, engine.sampleRate, pitch)
    }

    /** A feel's first bars, before it is chosen ([Grooves]); also with no piece open. */
    fun hearFeel(feel: Grooves.Feel) = hearThis("feel:${feel.id}") { Hearing.Heard(Hearing.start(Grooves.project(feel, ""), null, engine.sampleRate, 16.0), null) }

    private fun hearThis(key: String, make: () -> Hearing.Heard?) {
        val was = hearing
        stopHearing()
        if (was == key) return
        if (engine.playing) stop()
        wake(); claimed = true
        hearing = key; heardBegan = false
        scope.launch {
            val h = runCatching { withContext(Dispatchers.Default) { make() } }.getOrElse { Hearing.Heard(FloatArray(0), "That could not be heard: ${it.message ?: it.javaClass.simpleName}") }
            // another was pressed, or this one again, while it was being made
            if (hearing != key) return@launch
            if (h == null || h.why != null) { hearing = null; h?.why?.let { line = it }; return@launch }
            if (line in hushes) line = ""
            if (!quiet) audio.hushed?.let { line = it; hushes += it }
            engine.listen(h.samples); heardBegan = true
        }
    }
    private var heardBegan = false

    fun stopHearing() { if (hearing != null) { if (heardBegan) engine.stopListening(); hearing = null } }

    fun toggleLoop() { looping = !looping; engine.looping = looping }

    fun seek(beats: Double) { engine.seekBeats(beats); beat = beats }

    /** Once a frame: where the transport is, for the screen. */
    fun tick() {
        val now = engine.playing
        if (playing && !now) endTake()
        playing = now
        val b = engine.positionBeats
        if (b != beat) beat = b
        // a take played back; the same way out carries "Hear it", which is not one
        val sounding = engine.listening
        if (hearing != null && heardBegan && !sounding) hearing = null
        val l = sounding && hearing == null
        if (l != listening) listening = l
        // there is no way out to the speakers: nothing pretends to play, and why is said
        val trouble = if (quiet) null else audio.trouble
        if (trouble != null && (now || sounding)) { if (now) stop(); stopHearing(); engine.stopListening(); line = trouble }
        if (claimed && !now && !sounding && hearing == null) { claimed = false; if (!quiet) audio.release() }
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
        if (!quiet) audio.start()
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

    // ── recording what is played, watched as it goes ─────────────────────

    /** Recording what is played now: Record pressed and the piece playing. */
    val keysRecording: Boolean get() = armed && (playing || engine.playing)

    /** Record: the piece plays from the chosen block's start, and what is played goes into that block. Pressed again: stop. */
    fun recordKeys() {
        if (keysRecording) { stop(); armed = false; return }
        val p = project ?: return
        if (pattern == null || instrument == null) { line = "Choose a track that plays notes or drums, and a block to record into"; return }
        val from = (placed?.takeIf { it.pattern == patternId } ?: p.arrangement.firstOrNull { it.pattern == patternId && it.track == trackId })?.at ?: 0.0
        armed = true
        if (!engine.playing) { seek(from); play() }
        line = "Recording into ${pattern?.name}: play, then press Record again to stop"
    }

    /** What is being recorded, as it will land in the block (on the grid, inside the block's length). Empty when not recording. */
    fun recordedSoFar(): List<Note> {
        val tk = take ?: return emptyList()
        val len = project?.patterns?.get(takePattern)?.length ?: return emptyList()
        return tk.sofar(engine.positionBeats - takeFrom).map { it.copy(start = ((it.start % len) + len) % len) }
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
        if (clipChosen?.track != id) clipChosen = null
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

    /** A beat, a bass, chords or a tune as a track of its own: ready-made in [feel], or empty ([Grooves.add]). Its block is chosen. */
    fun addPart(part: Grooves.Part, feel: Grooves.Feel?) {
        val p = project ?: return
        stopHearing()
        val made = Grooves.add(p, part, feel)
        edit { made.project }
        trackId = made.track; patternId = made.pattern; clipChosen = null
        placed = project?.arrangement?.lastOrNull { it.track == made.track && it.pattern == made.pattern }
        val name = project?.track(made.track)?.name ?: ""
        line = if (feel != null) "$name added: ${feel.name.lowercase()}. Press Play to hear it" else "$name added, with an empty block to fill"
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
        val name = project?.track(id)?.name ?: return
        edit { p -> p.copy(tracks = p.tracks.filter { it.id != id }, arrangement = p.arrangement.filter { it.track != id }, clips = p.clips.filter { it.track != id }) }
        keepSelection()
        gone("Track $name removed")
    }

    // ── recordings on the timeline ───────────────────────────────────────

    /** A track with no instrument: it plays the recordings placed on it. */
    fun addAudioTrack() {
        val p = project ?: return
        val name = freeName("Recording")
        val tid = Ids.from(name, p.tracks.map { it.id })
        edit { it.copy(tracks = it.tracks + Track(tid, name, "")) }
        trackId = tid; placed = null; clipChosen = null
    }

    /** How long a recording in the project folder is, in seconds; null when it cannot be read. */
    fun secondsOf(file: String): Double? =
        folder?.let { ProjectFiles.sampleFile(it, file) }?.takeIf { it.isFile }?.let { runCatching { Samples.load(it).seconds }.getOrNull() }

    /** The recording [rel] (a file already in the project folder) onto the timeline at [at]: on the chosen track when that is one for recordings, otherwise on a new one. */
    private fun placeRecording(rel: String, seconds: Double, at: Double): Clip? {
        val p = project ?: return null
        var tid = track?.takeIf { it.instrument.isEmpty() }?.id
        val added = if (tid == null) { val name = freeName("Recording"); Track(Ids.from(name, p.tracks.map { it.id }), name, "").also { tid = it.id } } else null
        val clip = Clip(tid!!, rel, r3(maxOf(0.0, at)), 0.0, r3(seconds))
        edit { it.copy(tracks = if (added != null) it.tracks + added else it.tracks, clips = it.clips + clip) }
        trackId = tid; clipChosen = clip; placed = null
        return clip
    }

    fun replaceClip(old: Clip, new: Clip, save: Boolean) {
        edit(save) { p -> val k = p.clips.indexOf(old); if (k < 0) p else p.copy(clips = p.clips.toMutableList().also { it[k] = new }) }
        clipChosen = new
    }

    /** The recording goes from the timeline; its file stays in the folder. */
    fun removeClip(c: Clip) {
        edit { p -> val k = p.clips.indexOf(c); if (k < 0) p else p.copy(clips = p.clips.toMutableList().also { it.removeAt(k) }) }
        if (clipChosen == c) clipChosen = null
        gone("${c.file.substringAfterLast('/')} taken off the song")
    }

    /** How the person is asked for a sound file: the system's own dialog (the tests answer for it). */
    var askOpen: (onChosen: (File) -> Unit) -> Unit = { host.chooseSound(it) }

    fun importAsk() = askOpen { importSound(it) }

    /**
     * A WAV file from anywhere, onto the timeline at the bar the playhead is in: copied into the project's samples
     * (a file already there is used where it is), so the project folder holds everything it plays.
     */
    fun importSound(file: File) {
        val dir = folder ?: return
        val p = project ?: return
        val data = try { Wav.read(file) } catch (e: Exception) { line = "${file.name} cannot be read as a WAV file: ${e.message}"; return }
        if (data.mono.isEmpty()) { line = "${file.name} has no sound in it"; return }
        val samples = File(dir, ProjectFiles.SAMPLES)
        val rel = if (file.absoluteFile.parentFile == samples.absoluteFile && ProjectFiles.sampleFile(dir, "${ProjectFiles.SAMPLES}/${file.name}") != null) "${ProjectFiles.SAMPLES}/${file.name}" else {
            val base = Ids.from(file.name.substringBeforeLast('.'), emptyList())
            var name = "$base.wav"; var n = 2
            while (File(samples, name).exists()) name = "$base-${n++}.wav"
            try { samples.mkdirs(); SafeFile.write(File(samples, name), file.readBytes()) } catch (e: Exception) { line = "Could not copy ${file.name} into the project: ${e.message}"; return }
            "${ProjectFiles.SAMPLES}/$name"
        }
        val at = Math.floor(beat / p.barBeats + 1e-9) * p.barBeats
        val clip = placeRecording(rel, data.seconds, at) ?: return
        line = "$rel (${num(data.seconds)} s) is on ${project?.track(clip.track)?.name ?: clip.track} at ${Describe.barBeat(p, at)}"
    }

    /** A new empty pattern of one bar, placed after what the chosen track already plays. */
    fun newPattern() {
        val p = project ?: return
        val t = track ?: return
        var n = p.patterns.size + 1
        while (p.patterns.values.any { it.name == "Block $n" }) n++
        val pat = Pattern(Ids.from("pattern-$n", p.patterns.keys), "Block $n", p.barBeats)
        val pl = Placement(t.id, pat.id, endOf(p, t.id))
        edit { it.copy(patterns = it.patterns + (pat.id to pat), arrangement = it.arrangement + pl) }
        patternId = pat.id; placed = pl
    }

    /** A new empty block of one bar on [track] at [at], chosen: an empty place on the grid of tracks made into a block. */
    fun newPatternAt(track: String, at: Double) {
        val p = project ?: return
        val t = p.track(track) ?: return
        var n = p.patterns.size + 1
        while (p.patterns.values.any { it.name == "Block $n" }) n++
        val pat = Pattern(Ids.from("pattern-$n", p.patterns.keys), "Block $n", p.barBeats)
        val pl = Placement(t.id, pat.id, maxOf(0.0, at))
        edit { it.copy(patterns = it.patterns + (pat.id to pat), arrangement = it.arrangement + pl) }
        trackId = t.id; patternId = pat.id; placed = pl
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
        gone("${project?.patterns?.get(pl.pattern)?.name ?: "Block"} taken off the song")
    }

    fun setLoop(range: LoopRange?) = edit { it.copy(loop = range) }

    // ── blocks on the grid of tracks: move, repeat, copy and paste ───────

    /** A block copied, to be put down elsewhere. */
    var copiedBlock by mutableStateOf<Placement?>(null)

    /** The block once more straight after itself (what follows on its track moves along to make room). */
    fun repeatPlacement(pl: Placement) {
        val p = project ?: return
        val len = p.lengthOf(pl)
        val again = Arrange.repeat(p, pl) ?: return
        edit { again }
        placed = Placement(pl.track, pl.pattern, pl.at + len, pl.length)
        line = "${p.patterns[pl.pattern]?.name ?: "The block"} again after itself"
    }

    /** The copied block put down on [track] at [at] (a bar line); a drum block goes only where drums play, notes only where notes do. */
    fun pasteBlock(track: String, at: Double): Boolean {
        val p = project ?: return false
        val c = copiedBlock ?: return false
        val why = Arrange.whyNot(p, c, track)
        if (why != null) { line = why; return false }
        val pl = Placement(track, c.pattern, maxOf(0.0, at), c.length)
        edit { it.copy(arrangement = it.arrangement + pl) }
        placed = pl; selectTrack(track); placed = pl
        return true
    }

    /** A block moved to [at] on [track] (another track only where the same kind of sound plays). */
    fun moveBlock(pl: Placement, track: String, at: Double, save: Boolean) {
        val p = project ?: return
        val to = if (track != pl.track && Arrange.whyNot(p, pl, track) == null) track else pl.track
        replacePlacement(pl, pl.copy(track = to, at = maxOf(0.0, at)), save)
        if (to != trackId) { trackId = to }
    }

    /** How long the block plays on the timeline, by a bar more or less (longer repeats it, as Again does but in one block). */
    fun stretchBlock(pl: Placement, bars: Int) {
        val p = project ?: return
        val len = maxOf(p.barBeats, p.lengthOf(pl) + bars * p.barBeats)
        replacePlacement(pl, pl.copy(length = len), true)
    }

    // ── several notes at once ────────────────────────────────────────────

    private var chosenNotes by mutableStateOf<Set<Note>>(emptySet())
    private var chosenIn: String? = null

    /** The notes chosen in the pattern shown (by what they are: a note has no id in its file). Another pattern shown, none are. */
    val chosen: Set<Note> get() = if (chosenIn == patternId) chosenNotes else emptySet()

    fun choose(notes: Set<Note>) { chosenIn = patternId; chosenNotes = notes }
    fun clearChosen() = choose(emptySet())

    /** The grid's rows from the top: a kit's pieces, or every note from C8 down to C1. */
    fun shownPitches(): List<Int> = (instrument as? DrumInstrument)?.pieces?.map { it.pitch }?.sortedDescending() ?: (108 downTo 24).toList()

    /** Every note of the pattern that the grid shows (one on a pitch the kit has no piece for cannot be seen, so it is not taken). */
    fun chooseAll() {
        val pat = pattern ?: return
        val shown = shownPitches().toSet()
        choose(pat.notes.filterTo(LinkedHashSet()) { it.pitch in shown })
    }

    /** What was copied or cut, until something else is. */
    var clip by mutableStateOf<NoteClip?>(null)
        private set
    /** Where the next paste goes, and in which pattern that holds. */
    private var pasteIn: String? = null
    private var pasteAt = 0.0

    private fun notes(n: Int) = if (n == 1) "1 note" else "$n notes"

    fun copyChosen() {
        val c = NoteEdits.clip(chosen, grid, patternId) ?: return
        // pasted in the same pattern they go after themselves, so a phrase copied and pasted repeats in time
        clip = c; pasteIn = patternId; pasteAt = c.origin + c.span
        line = "${notes(c.notes.size)} copied"
    }

    fun cutChosen() {
        val pat = pattern ?: return
        val c = NoteEdits.clip(chosen, grid, pat.id) ?: return
        // what was cut goes back where it was, unless it is pasted elsewhere
        clip = c; pasteIn = pat.id; pasteAt = c.origin
        setPattern(pat.copy(notes = NoteEdits.without(pat.notes, chosen)))
        clearChosen()
        gone("${notes(c.notes.size)} cut")
    }

    fun deleteChosen() {
        val pat = pattern ?: return
        val gone = chosen
        if (gone.isEmpty()) return
        val left = NoteEdits.without(pat.notes, gone)
        setPattern(pat.copy(notes = left))
        clearChosen()
        gone("${notes(pat.notes.size - left.size)} removed")
    }

    /** What was copied, into the pattern shown: after the last paste there, or where it was copied from in a pattern it has not been pasted into yet. */
    fun paste() {
        val p = project ?: return
        val pat = pattern ?: return
        val c = clip ?: return
        val at = if (pasteIn == pat.id) pasteAt else c.origin
        val r = NoteEdits.paste(pat.notes, c, at, pat.length)
        if (r.pasted.isEmpty()) {
            line = if (r.beyond > 0) "No room in ${pat.name} from ${Describe.barBeat(p, at)}: make the block longer and paste again"
            else { pasteIn = pat.id; pasteAt = at + c.span; "Those notes are already there" }
            return
        }
        setPattern(pat.copy(notes = r.notes))
        choose(r.pasted)
        pasteIn = pat.id; pasteAt = at + c.span
        line = "${notes(r.pasted.size)} pasted at ${Describe.barBeat(p, at)}" +
            (if (r.beyond > 0) "; ${r.beyond} did not fit in the block (make it longer)" else "") +
            (if (r.doubles > 0) "; ${r.doubles} already there" else "")
    }

    // ── taking a piece out ───────────────────────────────────────────────

    /** The pattern goes from the project with the blocks that play it, and its file from the folder. Asked first by the screen; Undo is offered after. */
    fun deletePattern(id: String) {
        val pat = project?.patterns?.get(id) ?: return
        edit { Removal.pattern(it, id) }
        keepSelection()
        gone("Block ${pat.name} deleted")
    }

    /** The instrument goes with the tracks it plays and what is placed on them; its file goes from the folder (a recording it played stays). */
    fun deleteInstrument(id: String) {
        val inst = project?.instruments?.get(id) ?: return
        engine.allNotesOff(); held.clear()
        edit { Removal.instrument(it, id) }
        keepSelection()
        gone("Sound ${inst.name} deleted")
    }

    // ── the piece as a sound file ────────────────────────────────────────

    var exporting by mutableStateOf(false)
        private set
    /** How the person is asked where to save: the system's own dialog (the tests answer for it). */
    var askSave: (suggested: File, onChosen: (File) -> Unit) -> Unit = { suggested, then -> host.chooseSave(suggested, then) }

    /** Asks where, then writes the whole piece there as a WAV file. */
    fun exportAsk() {
        val dir = folder?.absoluteFile ?: return
        if (exporting) return
        // beside the project's folder, under its name: the project folder itself holds only the project
        askSave(File(dir.parentFile ?: dir, dir.name + ".wav")) { export(it) }
    }

    /** The whole piece as it stands in the window, to [target] (16-bit stereo; the same render as the `render` tool). Away from the window's thread. */
    fun export(target: File, onDone: (File?) -> Unit = {}) {
        val p = project ?: return
        val dir = folder
        val named = target.name.lowercase().endsWith(".wav")
        val out = if (named) target else File(target.absoluteFile.parentFile, target.name + ".wav")
        // the dialog asked about replacing the name that was typed, not the one with .wav added
        if (!named && out.exists()) { line = "${out.path} is already there: choose it by its full name to replace it"; return }
        // the whole piece is held as samples while it is written: one too long for this program's memory is said, not tried
        val minutes = (p.endBeats / p.tempo).coerceAtLeast(0.0)
        if (minutes * 60 * engine.sampleRate * 16 > Runtime.getRuntime().maxMemory() * 0.6) {
            line = "This song (${num(minutes)} minutes) is too long to export from the window: the render tool does it (see FORMAT.md)"; return
        }
        exporting = true
        line = "Exporting…"
        scope.launch {
            val r = withContext(Dispatchers.Default) { runCatching { Render.toWav(p, dir, out) } }
            exporting = false
            line = r.fold({ "Exported ${host.said(out)}: ${Render.said(it)}" }, { "Could not export to ${host.said(out)}: ${it.message ?: it.javaClass.simpleName}" })
            onDone(out.takeIf { r.isSuccess })
        }
    }

    // ── from the microphone ──────────────────────────────────────────────

    var recording by mutableStateOf(false)
        private set
    /** The last take, until something is made of it or it is let go. */
    var lastTake by mutableStateOf<FloatArray?>(null)

    /** The last take is being played back. */
    var listening by mutableStateOf(false)
        private set

    /** Where the transport was when the take in hand was begun along with the piece: where it belongs on the timeline. Null for a take made alone. */
    var takeAt by mutableStateOf<Double?>(null)
        private set

    // the microphone must not hear the last take played back
    fun record() { if (hearing != null) stopHearing(); engine.stopListening(); lastTake = null; tappedTempo = null; takeAt = null; mic.start(); recording = true }

    /**
     * Records while the piece plays (from where the playhead is; it is started if it was not playing), so that the take
     * can be laid on the timeline where it was sung. Listen on headphones: the microphone hears whatever the speakers play.
     */
    fun recordAlong() {
        record()
        takeAt = if (engine.playing) engine.positionBeats else beat
        if (!engine.playing) play()
    }

    /** The last take as it was recorded, once, through the same way out as everything else; nothing is made of it yet. */
    fun listenToTake() {
        val t = lastTake ?: return
        stopHearing(); wake(); claimed = true
        engine.listen(t)
        listening = true
    }

    fun stopListening() = engine.stopListening()

    /** The take is let go (or something was made of it). */
    fun dropTake() { engine.stopListening(); lastTake = null }

    fun stopRecording() {
        val samples = mic.stop()
        recording = false
        // made along with the piece: the piece stops with it
        if (takeAt != null && engine.playing) { engine.stop(); endTake() }
        mic.trouble?.let { line = it }
        lastTake = samples.takeIf { it.size > engine.sampleRate / 10 }
    }

    /** The take becomes a recording in the project and an instrument that plays it, on a track of its own. */
    fun keepTake(samples: FloatArray) {
        val dir = folder ?: return
        val p = project ?: return
        val rel = saveTake(dir, samples) ?: return
        val n = rel.substringAfterLast('-').removeSuffix(".wav")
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

    /** The take as an ordinary WAV file in the project's samples, under the next free name; null (and said) when it cannot be. */
    private fun saveTake(dir: File, samples: FloatArray): String? {
        if (samples.size < engine.sampleRate / 20) { line = "That take was too short to keep"; return null }
        var n = 1
        while (File(dir, "${ProjectFiles.SAMPLES}/take-$n.wav").exists()) n++
        val rel = "${ProjectFiles.SAMPLES}/take-$n.wav"
        try { Wav.write(File(dir, rel), samples, 1, engine.sampleRate) } catch (e: Exception) { line = "Could not save the recording: ${e.message}"; return null }
        return rel
    }

    /**
     * The take becomes a recording on the timeline, played as itself: where it was sung when it was made along with
     * the piece, otherwise at the playhead. On the chosen track when that is one for recordings, otherwise on a new one.
     */
    fun takeToTimeline(samples: FloatArray) {
        val dir = folder ?: return
        val p = project ?: return
        val rel = saveTake(dir, samples) ?: return
        val at = takeAt ?: (Math.round(beat * 4) / 4.0)
        val clip = placeRecording(rel, samples.size.toDouble() / engine.sampleRate, at) ?: return
        line = "Kept as $rel, on ${project?.track(clip.track)?.name ?: clip.track} at ${Describe.barBeat(p, clip.at)}"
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
            line = "${times.size} ${if (times.size == 1) "tap" else "taps"} heard, now in ${pat.name}"
        }
    }

    /**
     * Taps made on the screen (the phone's tap pad; seconds, in order) become a rhythm for the chosen track, as a
     * tapped recording does, with no microphone: on [pitch], or on a kit its first piece, otherwise middle C.
     */
    fun tapsToRhythm(times: List<Double>, pitch: Int? = null) {
        val p = project ?: return
        val on = pitch ?: (instrument as? DrumInstrument)?.pieces?.minByOrNull { it.pitch }?.pitch ?: 60
        val r = com.eumeter.eustudio.RollTouch.tapped(times, p.tempo, grid, on, p.barBeats)
        if (r == null) { line = "Tap at least twice to give a rhythm"; return }
        val (h, guess) = r
        val pat = land(h, "Tapped") ?: return
        tappedTempo = guess?.let { Math.round(it).toDouble() }?.takeIf { it != p.tempo }
        line = "${times.size} taps, now in ${pat.name}"
    }

    companion object {
        /** The one "Hear it" of the chosen track's whole sound. */
        const val HEAR = "sound"
        /** How many points a wave drawn in the window has. */
        const val WAVE_POINTS = 128
        private fun r3(d: Double): Double = Math.round(d * 1000.0) / 1000.0
        private fun num(d: Double): String = com.eumeter.eustudio.Json.number(Math.round(d * 100.0) / 100.0)
    }
}
