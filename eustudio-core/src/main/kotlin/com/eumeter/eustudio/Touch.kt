package com.eumeter.eustudio

/**
 * THE NOTE GRID UNDER A FINGER (the phone, 2026-12-09). A finger is wider
 * than a pointer and has no buttons, so the phone's grid asks less precision
 * of it: a tap on an empty place adds a note one step long, a tap on a note
 * chooses it, a note is moved by holding it and dragging, and its length by
 * holding its END (the last part of it) and dragging. These are the rules of
 * that, without a screen.
 */
object RollTouch {
    enum class Part { BODY, END }
    class Hit(val note: Note, val part: Part)

    /**
     * The note at [beat] on the row of [pitch]. [slop] (in beats: about a
     * fingertip at the grid's zoom) widens what counts as on a note, so a
     * short note can still be touched; a note the finger is on comes first,
     * and of several the one whose middle is nearest. [Part.END] is the note's last third, never less than [slop] of it.
     */
    fun hit(notes: List<Note>, beat: Double, pitch: Int, slop: Double): Hit? {
        val row = notes.filter { it.pitch == pitch }
        // a note the finger is really on comes before one it is only near
        val n = (row.filter { beat >= it.start && beat <= it.start + it.length }.ifEmpty { row.filter { beat >= it.start - slop && beat <= it.start + it.length + slop } })
            .minByOrNull { Math.abs(it.start + it.length / 2 - beat) } ?: return null
        val end = minOf(n.length / 2, maxOf(n.length / 3, slop))
        return Hit(n, if (beat >= n.start + n.length - end) Part.END else Part.BODY)
    }

    /** The note a tap on an empty place adds: on the grid line at or before the finger, one step long, cut at the pattern's end; none past it. */
    fun added(beat: Double, pitch: Int, grid: Double, length: Double, velocity: Double = 0.8): Note? {
        if (beat < 0 || beat >= length || pitch !in 0..127 || grid <= 0) return null
        val start = NoteEdits.r3(Math.floor(beat / grid + 1e-9) * grid)
        if (start >= length) return null
        return Note(start, NoteEdits.r3(minOf(grid, length - start)), pitch, velocity)
    }

    /**
     * The chosen notes made [beats] longer (or shorter, negative), on the
     * grid: none shorter than one step, none past the pattern's end. The
     * chosen notes are returned as they now are.
     */
    fun resized(notes: List<Note>, chosen: Set<Note>, beats: Double, grid: Double, length: Double): Edited {
        if (chosen.isEmpty() || grid <= 0) return Edited(notes, chosen)
        val steps = Math.round(beats / grid) * grid
        val now = LinkedHashSet<Note>()
        val out = notes.map { n ->
            if (n !in chosen) n else {
                val room = maxOf(grid, length - n.start)
                val l = NoteEdits.r3((Math.round((n.length + steps) / grid) * grid).coerceIn(minOf(grid, room), room))
                n.copy(length = l).also { now += it }
            }
        }
        return Edited(out, now)
    }

    /** How wide a beat is drawn, kept between seeing a whole long pattern and placing a sixteenth with a finger. */
    fun zoom(beatPx: Float, factor: Float, least: Float, most: Float): Float = (beatPx * factor).coerceIn(least, most)

    /**
     * Times tapped on the screen (seconds, in order) as a pattern: the tempo
     * the taps kept when they kept one (else [tempo]), the taps set on
     * [grid] from the first. The same as a tapped recording, without the
     * microphone. Null with fewer than two taps.
     */
    fun tapped(times: List<Double>, tempo: Double, grid: Double, pitch: Int, barBeats: Double): Pair<Heard, Double?>? {
        if (times.size < 2) return null
        val from = times.map { it - times.first() }
        val guess = Tap.tempo(from)
        return Tap.toPattern(from, guess ?: tempo, grid, pitch, barBeats) to guess
    }
}
