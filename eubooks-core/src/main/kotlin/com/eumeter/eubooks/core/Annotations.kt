package com.eumeter.eubooks.core

import org.json.JSONObject
import java.security.MessageDigest

/**
 * WHERE A HIGHLIGHT SITS (docs/EUBOOKS.md §4) — one model for highlights made in
 * eubooks and highlights imported from Kindle, which is what makes it one
 * pipeline.
 *
 * - [exact], [prefix], [suffix]: the words themselves and a few around them
 *   (W3C Web Annotation's TextQuoteSelector). They outlive any edition change.
 * - [chapter], [start], [end]: our own fast position — the spine item and the
 *   character range in that chapter's plain text. Tried first; when the words
 *   there are no longer [exact] (another copy of the book), the quote is
 *   searched again.
 *
 * A position with no words (a bookmark) has start == end and an empty [exact].
 */
data class Anchor(
    val exact: String,
    val prefix: String = "",
    val suffix: String = "",
    val chapter: Int = -1,
    val start: Int = -1,
    val end: Int = -1,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("exact", exact).put("prefix", prefix).put("suffix", suffix)
        .put("chapter", chapter).put("start", start).put("end", end)

    companion object {
        private const val AROUND = 32

        /** The anchor for [start, end) of [chapterText], with its surrounding words. */
        fun of(chapter: Int, chapterText: String, start: Int, end: Int): Anchor = Anchor(
            exact = chapterText.substring(start, end),
            prefix = chapterText.substring(maxOf(0, start - AROUND), start),
            suffix = chapterText.substring(end, minOf(chapterText.length, end + AROUND)),
            chapter = chapter, start = start, end = end,
        )

        fun fromJson(o: JSONObject) = Anchor(
            o.optString("exact"), o.optString("prefix"), o.optString("suffix"),
            o.optInt("chapter", -1), o.optInt("start", -1), o.optInt("end", -1),
        )
    }
}

enum class Kind { HIGHLIGHT, NOTE, BOOKMARK }

/**
 * How sure the place is. [CHECK] is shown to the person to confirm (a weak
 * match, a quote found in several places, an end that had to be guessed);
 * [UNPLACED] is kept and listed, never dropped (docs/EUBOOKS.md).
 */
enum class Placement { PLACED, CHECK, UNPLACED }

/**
 * WHAT A ROW SAYS of its highlight (docs/EUBOOKS.md, "Who said what"). A row carries the highlight whole, for whoever
 * reads only the newest one (every eubooks before 2026-12-26); [Annotation.says] names the facts the person changed
 * with it, and only those are taken from it ([Marks]). [PLACE]: where it sits. [GONE]: removed, or put back.
 */
enum class Fact { COLOUR, NOTE, PLACE, GONE }

/**
 * ONE ROW PER HIGHLIGHT, NOTE OR BOOKMARK (the family's raw-rows rule). Rows are
 * appended to the device's journal and none is ever changed; how a highlight stands is worked out from
 * all its rows, fact by fact ([Marks]), and [deleted] is a tombstone.
 *
 * [quote] keeps the text as it came in (from Kindle: possibly cut short by the
 * export limit), apart from [anchor], which holds what was found in the book.
 */
data class Annotation(
    val uid: String,
    /** The book: the hash of its file's bytes (the name eusync carries it under). */
    val book: String,
    val kind: Kind,
    val anchor: Anchor?,
    val placement: Placement,
    val quote: String = "",
    val note: String = "",
    val colour: String = "",
    /** "eubooks", "kindle-notebook" or "kindle-clippings". */
    val source: String = "eubooks",
    /** 0..1: how well the words in the book matched [quote]; 1 for highlights made here. */
    val score: Double = 1.0,
    /** The end could not be read from the import (an export-limit cut) and was set at the sentence's end. */
    val endGuessed: Boolean = false,
    /** Kindle's own page / location, kept as they were for the person to see. */
    val kindlePage: String = "",
    val kindleLocation: String = "",
    /** When it was made, as the source said it (Kindle's date text is localised and kept verbatim). */
    val made: String = "",
    /**
     * [made] as a moment, when it names one ([KindleDates.parse]: the Kindle's clock time taken as it stands, in
     * milliseconds); 0 when the source gave no date (the Kindle apps and Kindle's website give none) or for a row made
     * here, whose time is [updatedAt]. A row written before this field existed is read with it worked out from [made].
     */
    val madeAt: Long = 0,
    val updatedAt: Long = 0,
    val writer: String = "",
    val deleted: Boolean = false,
    /** The facts this row says; null: a row of an older eubooks, which said none by name (worked out in [Marks]). Empty: it says nothing, it is there for older ones to read. */
    val says: Set<Fact>? = null,
    /** "kindle" when an import says it and not the person: what the person said of the same fact stands. */
    val by: String = "",
    /** The notes (by their ids, [Marks.idOf]) that stood when this was said: a note takes their place, a removal takes them along. */
    val over: List<String> = emptyList(),
    /** Removed because it became one with this highlight. */
    val into: String = "",
    /** The book file whose text [anchor]'s numbers are of, when that is not [book] itself (its file was changed; Store "which book"). */
    val file: String = "",
    // ── worked out by [Marks], never written ──
    /** The notes that stand now (more than one when two devices wrote apart), to be named by whoever says something next. */
    val heads: List<String> = emptyList(),
    /** The facts the person said here themselves. */
    val own: Set<Fact> = emptySet(),
    /** Two devices wrote different notes, neither knowing of the other: [note] holds both. */
    val apart: Boolean = false,
    /** Removed on one device while a note was being written on another: it stays, for the note. */
    val rescued: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("uid", uid).put("book", book).put("kind", kind.name)
        .put("anchor", anchor?.toJson() ?: JSONObject.NULL)
        .put("placement", placement.name).put("quote", quote).put("note", note).put("colour", colour)
        .put("source", source).put("score", score).put("endGuessed", endGuessed)
        .put("kindlePage", kindlePage).put("kindleLocation", kindleLocation).put("made", made).put("madeAt", madeAt)
        .put("updatedAt", updatedAt).put("writer", writer).put("deleted", deleted).also { o ->
            says?.let { o.put("says", org.json.JSONArray(it.map { f -> f.name.lowercase() })) }
            if (by.isNotEmpty()) o.put("by", by)
            if (over.isNotEmpty()) o.put("over", org.json.JSONArray(over))
            if (into.isNotEmpty()) o.put("into", into)
            if (file.isNotEmpty()) o.put("file", file)
        }

    /** The words it is about: as they stand in the book, else as they came. */
    val words: String get() = anchor?.exact?.ifBlank { null } ?: quote

    companion object {
        fun fromJson(o: JSONObject) = Annotation(
            uid = o.getString("uid"), book = o.getString("book"),
            kind = runCatching { Kind.valueOf(o.getString("kind")) }.getOrDefault(Kind.HIGHLIGHT),
            anchor = o.optJSONObject("anchor")?.let { Anchor.fromJson(it) },
            placement = runCatching { Placement.valueOf(o.getString("placement")) }.getOrDefault(Placement.CHECK),
            quote = o.optString("quote"), note = o.optString("note"), colour = o.optString("colour"),
            source = o.optString("source", "eubooks"), score = o.optDouble("score", 1.0),
            endGuessed = o.optBoolean("endGuessed"),
            kindlePage = o.optString("kindlePage"), kindleLocation = o.optString("kindleLocation"),
            made = o.optString("made"),
            madeAt = o.optLong("madeAt").let { at -> if (at != 0L) at else o.optString("made").let { if (it.isEmpty()) 0L else KindleDates.parse(it) } },
            updatedAt = o.optLong("updatedAt"),
            writer = o.optString("writer"), deleted = o.optBoolean("deleted"),
            says = o.optJSONArray("says")?.let { a -> (0 until a.length()).mapNotNull { i -> Fact.entries.firstOrNull { f -> f.name.equals(a.optString(i), true) } }.toSet() },
            by = o.optString("by"), over = o.optJSONArray("over")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty(),
            into = o.optString("into"), file = o.optString("file"),
        )

        /** A journal's line as a row; null when it is none (a torn or an empty line). */
        fun parse(line: String): Annotation? = if (line.isBlank()) null else runCatching { fromJson(JSONObject(line)) }.getOrNull()

        /** Journal lines → the highlights as they stand ([Marks]); removed ones drop out. */
        fun current(lines: Sequence<String>): List<Annotation> = latest(lines).values.filter { !it.deleted }

        /** Journal lines → every highlight as it stands, the removed ones included (an import must not bring back what the person removed). */
        fun latest(lines: Sequence<String>): Map<String, Annotation> {
            val m = Marks(); lines.forEach { l -> parse(l)?.let { m.add(it) } }
            return m.all()
        }

        /**
         * A stable id for an imported row, so importing the same file twice changes nothing — and the
         * same highlight from both Kindle sources is one row: built from where it starts and how its
         * words begin, never from its whole text (the app export may have cut it short).
         */
        fun importUid(book: String, c: KindleClip): String = importUid(book, c.kind, c.locStart, c.text, c.nth)
        fun importUid(book: String, kind: Kind, locationStart: Int?, quote: String, /** The same once more in one export ([KindleClip.nth]). */ nth: Int = 0): String {
            val md = MessageDigest.getInstance("SHA-256")
            md.update("$book|${kind.name}|${locationStart ?: ""}|${Fold.key(quote).take(48)}${if (nth > 0) "|$nth" else ""}".toByteArray())
            return md.digest().take(12).joinToString("") { "%02x".format(it) }
        }
    }
}
