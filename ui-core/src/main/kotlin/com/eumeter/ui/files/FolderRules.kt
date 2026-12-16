package com.eumeter.ui.files

/**
 * THE FILES LYING BESIDE THE OPEN ONE — what makes "next" and "previous"
 * possible (a folder's pictures to swipe through, its sound and video to go
 * on to) and finds a video's subtitle file. The rules are pure
 * ([FolderRules], held by FolderRulesTest); the reading is Android's.
 *
 * euview holds no storage permission, so a folder can be read only where a
 * grant already reaches it: a file:// path, or a file inside a folder the
 * person added to Places. A file another app lent for one look (a mail's
 * attachment, a gallery's share) has no folder euview may see; it stays one
 * file, with no next or previous shown.
 */
object FolderRules {

    /**
     * Names as people number them: "Episode 2" before "Episode 10", capitals
     * and small letters alike. Runs of digits compare as numbers, the rest
     * letter by letter. (A folder's files have no order of the person's own
     * to follow; this is the one a series or an album is in.)
     */
    val natural: Comparator<String> = Comparator { a, b -> compareNatural(a, b) }

    fun compareNatural(a: String, b: String): Int {
        var i = 0; var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]; val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var ei = i; while (ei < a.length && a[ei].isDigit()) ei++
                var ej = j; while (ej < b.length && b[ej].isDigit()) ej++
                val na = a.substring(i, ei).trimStart('0'); val nb = b.substring(j, ej).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val c = na.compareTo(nb)
                if (c != 0) return c
                i = ei; j = ej
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (c != 0) return c
                i++; j++
            }
        }
        val rest = (a.length - i) - (b.length - j)
        return if (rest != 0) rest else a.compareTo(b)
    }

    /** The place one step on (or back) from [index] in a list of [size]; null at either end: a folder does not go round. */
    fun step(size: Int, index: Int, forward: Boolean): Int? {
        if (index !in 0 until size) return null
        val to = if (forward) index + 1 else index - 1
        return to.takeIf { it in 0 until size }
    }

    /** The subtitle kinds the player reads, by file ending, with the type it is told. */
    val SUBTITLE_TYPES = mapOf(
        "srt" to "application/x-subrip",
        "vtt" to "text/vtt",
        "ssa" to "text/x-ssa",
        "ass" to "text/x-ssa",
    )

    /** A subtitle file found beside a video: its name, the player's type for it, the language its name says ("film.en.srt"), if any. */
    data class Subtitle(val name: String, val mime: String, val language: String?)

    /**
     * The subtitle files among [names] that belong to [video]: the same name
     * with a subtitle ending ("film.srt"), or with a word between
     * ("film.en.srt", "film.forced.vtt"). The plain one first, then by name.
     */
    fun subtitlesFor(video: String, names: List<String>): List<Subtitle> {
        val base = video.substringBeforeLast('.', video)
        if (base.isEmpty()) return emptyList()
        return names.mapNotNull { n ->
            val mime = SUBTITLE_TYPES[n.substringAfterLast('.', "").lowercase()] ?: return@mapNotNull null
            val stem = n.substringBeforeLast('.')
            when {
                stem.equals(base, ignoreCase = true) -> Subtitle(n, mime, null)
                stem.startsWith("$base.", ignoreCase = true) -> {
                    val word = stem.substring(base.length + 1)
                    // "en", "eng", "pt-BR" read as a language; anything else ("forced", "sdh") is only part of the name
                    Subtitle(n, mime, word.takeIf { Regex("[A-Za-z]{2,3}([-_][A-Za-z]{2,4})?").matches(it) }?.replace('_', '-'))
                }
                else -> null
            }
        }.sortedWith(
            compareBy<Subtitle>({ !it.name.substringBeforeLast('.').equals(base, ignoreCase = true) }, { it.language != null })
                .thenComparator { x, y -> compareNatural(x.name, y.name) },
        )
    }
}
