package com.eumeter.eustudio

/**
 * WHAT WAS, AND WHAT WAS UNDONE: two stacks. A new act goes on the first and
 * empties the second (after a new act there is nothing left to do again).
 */
class History<T>(private val limit: Int = 200) {
    private val back = ArrayDeque<T>()
    private val forward = ArrayDeque<T>()

    val canUndo: Boolean get() = back.isNotEmpty()
    val canRedo: Boolean get() = forward.isNotEmpty()

    /** Something was changed: [was] is what it was before. */
    fun did(was: T) {
        back.addLast(was)
        while (back.size > limit) back.removeFirst()
        forward.clear()
    }

    /** One step back from [now]; null when there is none. */
    fun undo(now: T): T? {
        val to = back.removeLastOrNull() ?: return null
        forward.addLast(now)
        return to
    }

    /** The step last undone, again; null when there is none. */
    fun redo(now: T): T? {
        val to = forward.removeLastOrNull() ?: return null
        back.addLast(now)
        return to
    }

    fun clear() { back.clear(); forward.clear() }
}

/**
 * Notes lifted from a pattern to be put down again: their starts counted
 * from the first of them. [origin] is where that first one was, [span] how
 * much time they took (on the grid they were copied on), [from] the pattern.
 */
data class NoteClip(val notes: List<Note>, val origin: Double, val span: Double, val from: String? = null)

/** A pattern's notes after an edit to some of them, and which of the new notes are the chosen ones. */
class Edited(val notes: List<Note>, val chosen: Set<Note>)

/** A pattern's notes after a paste: [pasted] are the new ones; [beyond] did not fit in the pattern, [doubles] were already there. */
class Pasted(val notes: List<Note>, val pasted: Set<Note>, val beyond: Int, val doubles: Int)

/**
 * EDITS TO SEVERAL NOTES AT ONCE. The chosen notes are named by what they
 * are (a note has no id in its file): two notes alike in everything are
 * chosen together. A note keeps its place in the pattern's list, so a file
 * a helper is reading does not reshuffle because something was dragged.
 */
object NoteEdits {
    fun r3(d: Double): Double = Math.round(d * 1000.0) / 1000.0

    /** The notes sounding anywhere between [from] and [to] (beats) on one of [pitches]: what a rubber band holds. */
    fun inBox(notes: List<Note>, from: Double, to: Double, pitches: Set<Int>): Set<Note> {
        val a = minOf(from, to); val b = maxOf(from, to)
        return notes.filterTo(LinkedHashSet()) { it.pitch in pitches && it.start < b && it.start + it.length > a }
    }

    fun toggle(chosen: Set<Note>, n: Note): Set<Note> = if (n in chosen) chosen - n else chosen + n

    fun without(notes: List<Note>, chosen: Set<Note>): List<Note> = notes.filter { it !in chosen }

    /**
     * The chosen notes moved together by [beats] and by [rows] rows of
     * [shown] (the grid's rows from the top: every pitch for an instrument,
     * the pieces of a kit, so a row is not always a semitone). They move as
     * one: the whole group stops when its first note reaches the start, its
     * last the pattern's last [grid] step, or one of them the top or bottom.
     */
    fun moved(notes: List<Note>, chosen: Set<Note>, beats: Double, rows: Int, shown: List<Int>, length: Double, grid: Double): Edited {
        val group = notes.filter { it in chosen }
        if (group.isEmpty()) return Edited(notes, emptySet())
        val first = group.minOf { it.start }; val last = group.maxOf { it.start }
        val db = beats.coerceIn(minOf(0.0, -first), maxOf(0.0, length - grid - last))
        val at = group.mapNotNull { n -> shown.indexOf(n.pitch).takeIf { it >= 0 } }
        val dr = if (at.isEmpty()) 0 else rows.coerceIn(minOf(0, -at.min()), maxOf(0, shown.size - 1 - at.max()))
        val out = LinkedHashSet<Note>()
        val all = notes.map { n ->
            if (n !in chosen) n else {
                val r = shown.indexOf(n.pitch)
                n.copy(start = r3(n.start + db), pitch = if (r < 0) n.pitch else shown[r + dr]).also { out += it }
            }
        }
        return Edited(all, out)
    }

    /** How hard the chosen notes are played, 0..1. */
    fun velocity(notes: List<Note>, chosen: Set<Note>, velocity: Double): Edited {
        val v = Math.round(velocity.coerceIn(0.0, 1.0) * 100.0) / 100.0
        val out = LinkedHashSet<Note>()
        val all = notes.map { n -> if (n !in chosen) n else n.copy(velocity = v).also { out += it } }
        return Edited(all, out)
    }

    /** [chosen] as something to paste; null when nothing is chosen. */
    fun clip(chosen: Collection<Note>, grid: Double, from: String? = null): NoteClip? {
        if (chosen.isEmpty()) return null
        val origin = chosen.minOf { it.start }
        val end = chosen.maxOf { it.start + it.length }
        // the time they take, on the grid: pasted after themselves, a phrase repeats in time
        val span = maxOf(grid, Math.ceil((end - origin) / grid - 1e-9) * grid)
        return NoteClip(chosen.sortedWith(compareBy({ it.start }, { it.pitch })).map { it.copy(start = r3(it.start - origin)) }, origin, r3(span), from)
    }

    /** [clip] put down with its first note at [at]. A note that would start at or after [length] is left out (it would never sound), as is one already there. */
    fun paste(notes: List<Note>, clip: NoteClip, at: Double, length: Double): Pasted {
        val out = LinkedHashSet<Note>()
        var beyond = 0; var doubles = 0
        for (n in clip.notes) {
            val to = n.copy(start = r3(at + n.start))
            when {
                to.start >= length || to.start < 0.0 -> beyond++
                to in notes || to in out -> doubles++
                else -> out += to
            }
        }
        return Pasted(notes + out, out, beyond, doubles)
    }

    /**
     * A LINE DRAWN ACROSS THE GRID, as notes beside those already there.
     * [steps] says, for each grid step the line passed (0 is the pattern's
     * start), the pitch it was at. With [join], steps side by side on one
     * pitch are one held note (a level stretch of the line is a long note);
     * without it every step is a stroke of its own (a kit). A step past the
     * pattern's end, or where a note of that pitch already sounds, is left out.
     */
    fun line(notes: List<Note>, steps: Map<Int, Int>, grid: Double, length: Double, join: Boolean, velocity: Double = 0.8): Edited {
        val out = ArrayList<Note>()
        var runFrom = -1; var runTo = -1; var runPitch = 0
        fun close() {
            if (runFrom >= 0) out += Note(r3(runFrom * grid), r3((runTo - runFrom + 1) * grid), runPitch, velocity)
            runFrom = -1
        }
        for ((k, pitch) in steps.toSortedMap()) {
            val start = k * grid
            val taken = k < 0 || start >= length - 1e-9 || notes.any { it.pitch == pitch && it.start < start + grid - 1e-9 && it.start + it.length > start + 1e-9 }
            if (taken) { close(); continue }
            if (join && runFrom >= 0 && pitch == runPitch && k == runTo + 1) runTo = k
            else { close(); runFrom = k; runTo = k; runPitch = pitch }
        }
        close()
        return Edited(notes + out, LinkedHashSet(out))
    }
}

/**
 * THE LINE IN HAND while it is being drawn: where the pointer was seen
 * ([to]: a grid step and a row of the grid), with the steps between two
 * sightings filled in along a straight line, so a fast stroke leaves no gaps.
 * A step passed again takes the new pitch. With a [scale], each pitch is set
 * on the nearest note of it that the grid shows.
 */
class DrawnLine(private val shown: List<Int>, private val scale: Scale? = null) {
    /** Grid step → pitch. */
    val steps = java.util.TreeMap<Int, Int>()
    private var lastStep = Int.MIN_VALUE
    private var lastRow = 0

    private fun pitchAt(row: Int): Int {
        val p = shown[row.coerceIn(0, shown.size - 1)]
        val s = scale ?: return p
        return s.nearest(p).takeIf { it in shown } ?: p
    }

    /** The pitch now at [step], after the pointer was seen there on [row]. */
    fun to(step: Int, row: Int): Int {
        if (shown.isEmpty()) return 0
        if (lastStep == Int.MIN_VALUE || step == lastStep) steps[step] = pitchAt(row)
        else {
            val dir = if (step > lastStep) 1 else -1
            var k = lastStep + dir
            while (true) {
                val f = (k - lastStep).toDouble() / (step - lastStep)
                steps[k] = pitchAt(Math.round(lastRow + (row - lastRow) * f).toInt())
                if (k == step) break
                k += dir
            }
        }
        lastStep = step; lastRow = row
        return steps.getValue(step)
    }
}

/**
 * TAKING A PIECE OUT OF THE PROJECT, with what cannot stay without it, and
 * the words for the question asked first. (Writing the project afterwards
 * removes the piece's file: ProjectFiles.write.)
 */
object Removal {
    /** The pattern goes, and every block on the timeline that plays it. */
    fun pattern(p: Project, id: String): Project =
        p.copy(patterns = p.patterns - id, arrangement = p.arrangement.filter { it.pattern != id })

    /** The instrument goes, with the tracks it plays and what is placed on them. Patterns stay: a pattern belongs to no instrument. */
    fun instrument(p: Project, id: String): Project {
        val gone = p.tracks.filter { it.instrument == id }.map { it.id }.toSet()
        return p.copy(instruments = p.instruments - id, tracks = p.tracks.filter { it.id !in gone }, arrangement = p.arrangement.filter { it.track !in gone },
            clips = p.clips.filter { it.track !in gone })
    }

    private fun blocks(n: Int) = if (n == 1) "1 block" else "$n blocks"

    /** What deleting the pattern takes with it, for the question. */
    fun askPattern(p: Project, id: String): String {
        val pat = p.patterns[id]
        val notes = pat?.notes?.size ?: 0
        val uses = p.arrangement.count { it.pattern == id }
        return "Its ${if (notes == 1) "1 note goes" else "$notes notes go"}" +
            (if (uses > 0) ", and the ${blocks(uses)} on the timeline that ${if (uses == 1) "plays" else "play"} it" else "") +
            ". The file patterns/$id.json is removed. Undo brings it all back."
    }

    /** What deleting the instrument takes with it, for the question. */
    fun askInstrument(p: Project, id: String): String {
        val tracks = p.tracks.filter { it.instrument == id }
        val ids = tracks.map { it.id }.toSet()
        val uses = p.arrangement.count { it.track in ids } + p.clips.count { it.track in ids }
        val b = StringBuilder()
        when (tracks.size) {
            0 -> b.append("No track plays it.")
            1 -> b.append("The track ${tracks[0].name}, which it plays, goes with it")
            else -> b.append("The tracks ${tracks.joinToString(", ") { it.name }}, which it plays, go with it")
        }
        if (tracks.isNotEmpty()) b.append(if (uses > 0) ", and the ${blocks(uses)} placed on ${if (tracks.size == 1) "it" else "them"}. " else ". ").append("The patterns stay.")
        b.append(" The file instruments/$id.json is removed")
        (p.instruments[id] as? SamplerInstrument)?.let { b.append("; its recording ${it.sample} stays in the folder") }
        b.append(". Undo brings it all back.")
        return b.toString()
    }
}
