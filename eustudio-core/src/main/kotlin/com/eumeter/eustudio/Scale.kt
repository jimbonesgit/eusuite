package com.eumeter.eustudio

/**
 * THE PROJECT'S KEY, UNDERSTOOD. `"key"` in project.json is a text for people
 * ("A minor", "F# major", "Bb dorian"); when it names a note and a scale this
 * reads which of the twelve notes belong to it, so that a line drawn across
 * the note grid can keep to them. A text that is not understood is no scale
 * (null), and nothing is refused for it.
 */
class Scale private constructor(
    /** 0 = C … 11 = B. */
    val root: Int,
    /** As it is said back: "A minor". */
    val name: String,
    /** Which semitones above the root belong (0 is always one of them). */
    val steps: Set<Int>,
) {
    fun has(pitch: Int): Boolean = Math.floorMod(pitch - root, 12) in steps

    /** [pitch] itself when it belongs, else the nearest note that does; of two as near, the lower. */
    fun nearest(pitch: Int): Int {
        for (d in 0..6) {
            if (has(pitch - d)) return pitch - d
            if (has(pitch + d)) return pitch + d
        }
        return pitch
    }

    companion object {
        private val LETTERS = mapOf('C' to 0, 'D' to 2, 'E' to 4, 'F' to 5, 'G' to 7, 'A' to 9, 'B' to 11)
        private val NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

        /** The scales known, by the words that name them. The first word of each list is how it is said back. */
        private val KINDS: List<Pair<List<String>, Set<Int>>> = listOf(
            listOf("major", "maj", "ionian") to setOf(0, 2, 4, 5, 7, 9, 11),
            listOf("minor", "min", "m", "aeolian", "natural minor") to setOf(0, 2, 3, 5, 7, 8, 10),
            listOf("harmonic minor") to setOf(0, 2, 3, 5, 7, 8, 11),
            listOf("melodic minor") to setOf(0, 2, 3, 5, 7, 9, 11),
            listOf("dorian") to setOf(0, 2, 3, 5, 7, 9, 10),
            listOf("phrygian") to setOf(0, 1, 3, 5, 7, 8, 10),
            listOf("lydian") to setOf(0, 2, 4, 6, 7, 9, 11),
            listOf("mixolydian") to setOf(0, 2, 4, 5, 7, 9, 10),
            listOf("locrian") to setOf(0, 1, 3, 5, 6, 8, 10),
            listOf("major pentatonic", "pentatonic") to setOf(0, 2, 4, 7, 9),
            listOf("minor pentatonic") to setOf(0, 3, 5, 7, 10),
            listOf("blues") to setOf(0, 3, 5, 6, 7, 10),
            listOf("whole tone") to setOf(0, 2, 4, 6, 8, 10),
            listOf("chromatic") to (0..11).toSet(),
        )

        /** What the kinds are called, for a hint: "major, minor, harmonic minor, …". */
        val KNOWN: String = KINDS.joinToString(", ") { it.first[0] }

        /** The scale [key] names, or null when it is empty or not understood. "C" alone is C major; "Am" is A minor. */
        fun of(key: String?): Scale? {
            val t = key?.trim().orEmpty()
            if (t.isEmpty()) return null
            var root = LETTERS[t[0].uppercaseChar()] ?: return null
            var at = 1
            while (at < t.length && t[at] in "#♯b♭") {
                // "b" straight after the letter is a flat only when a scale's word does not start there ("B blues" has a space)
                root += if (t[at] == '#' || t[at] == '♯') 1 else -1
                at++
            }
            val rest = t.substring(at).trim().lowercase().replace(Regex("[\\s_-]+"), " ")
            val kind = if (rest.isEmpty()) KINDS[0] else KINDS.firstOrNull { rest in it.first } ?: return null
            root = Math.floorMod(root, 12)
            return Scale(root, NAMES[root] + " " + kind.first[0], kind.second)
        }
    }
}
