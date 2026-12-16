package com.eumeter.eutube.tv

/**
 * WHAT THE TV'S HOME SHOWS, AND IN WHAT ORDER (Jim, 2026-12-04: "a customizable home grid for like recommended,
 * followed creators, so on so forth"). On a TV the parts of Home are its rows; each is put first, second … or taken
 * off, with the arrows and OK alone. The rules only, pure Kotlin, tested on the JVM (eutubephone/src/test/…/tv);
 * [TvHome] loads the rows and shows the choice.
 */
object HomeRows {
    /** A part of Home. [key] is what is stored: never change one. */
    enum class Row(val key: String) {
        /** YouTube's own first shelf. */
        RECOMMENDED("recommended"),
        /** The newest from everyone the person follows. */
        FOLLOWING("following"),
        /** The people followed, as faces; those with something new first. */
        CREATORS("creators"),
        HISTORY("history"),
        PLAYLISTS("playlists"),
        /** The rest of what YouTube puts on its home. */
        MORE("more"),
    }

    val SUGGESTED = listOf(Row.RECOMMENDED, Row.FOLLOWING, Row.CREATORS, Row.HISTORY, Row.MORE)

    /** Every row taken off. A word, because an empty store reads back as nothing stored. */
    private const val NONE = "none"

    /** The rows shown, in order. Nothing stored is the suggestion; a word not known is skipped. */
    fun read(stored: String?): List<Row> = when (stored) {
        null -> SUGGESTED
        else -> stored.split(',').mapNotNull { k -> Row.values().firstOrNull { it.key == k.trim() } }.distinct()
    }

    /** What to store: null for the suggestion itself, so a later suggestion reaches who never changed anything. */
    fun write(rows: List<Row>): String? = when {
        rows == SUGGESTED -> null
        rows.isEmpty() -> NONE
        else -> rows.joinToString(",") { it.key }
    }

    /** [row] at [place] (0 = first), the others keeping their order; null takes it off. */
    fun put(rows: List<Row>, row: Row, place: Int?): List<Row> {
        val others = rows - row
        return if (place == null) others else others.toMutableList().apply { add(place.coerceIn(0, others.size), row) }
    }

    /** How many places [row] can choose among: every row shown, and its own. */
    fun places(rows: List<Row>, row: Row): Int = (rows - row).size + 1
}
