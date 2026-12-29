package com.eumeter.eubooks.core

import org.json.JSONObject

/**
 * WHAT THE PERSON SAID OF A BOOK (`state/<device>.jsonl`, one journal per device, carried by eusync as the notes and
 * places are): its title and authors as they corrected them, that they have read it, that they are not reading it,
 * which picture is its cover. One row per word said: the book (its file's hash, so the same file added again finds
 * it), what is said ([key]), the word ([value]) and when. The NEWEST row of a book and key is how it stands, on every
 * device; nothing a later reading of the file finds ever overwrites it.
 */
object BookState {
    /** The title as the person wrote it; empty: the book's own again. */
    const val TITLE = "title"
    /** The authors as the person wrote them, one a line; empty: the book's own again. */
    const val AUTHORS = "authors"
    /** "read" or "unread", by the person's word. Never moves the place in the book and invents no date. */
    const val READ = "read"
    /** Written until 2026-12-28 ("on" / "off", whether opening a book counted as reading it). Read by nothing now; rows of it stay in the files and are carried as any key. */
    const val READING = "reading"
    /** The cover the person chose: a picture's path inside the book, or "own" for one they picked from their files. */
    const val COVER = "cover"
    /** The book-id under which the person's collections stand: key = a collection's id, value = its name (empty: removed). */
    const val COLLECTIONS = "@collections"
    /** With a collection's id after it: "1" when the book is in that collection, empty when taken out. */
    const val IN = "in:"
    /** With another id after it: "1", that this book's text is that other file's ("found" by eubooks: the file was changed, or a newer edition). */
    const val FOUND = "found:"
    /** The same by the person's own word, "yes" or "no": it stands over what eubooks found. */
    const val IS = "is:"

    data class Row(val book: String, val key: String, val value: String, val at: Long, val device: String) {
        fun toJson(): String = JSONObject().put("book", book).put("key", key).put("value", value).put("at", at).put("device", device).toString()
    }

    fun parse(line: String): Row? = if (line.isBlank()) null else runCatching {
        val o = JSONObject(line)
        Row(o.getString("book"), o.getString("key"), o.optString("value"), o.optLong("at"), o.optString("device")).takeIf { it.book.isNotEmpty() && it.key.isNotEmpty() }
    }.getOrNull()

    /** Every book's newest row of each key. Of two said in the same moment, the device whose name sorts last, so every device agrees. */
    fun current(lines: Sequence<String>): Map<String, Map<String, Row>> {
        val out = HashMap<String, HashMap<String, Row>>()
        for (l in lines) {
            val r = parse(l) ?: continue
            val of = out.getOrPut(r.book) { HashMap() }
            val had = of[r.key]
            if (had == null || r.at > had.at || (r.at == had.at && r.device >= had.device)) of[r.key] = r
        }
        return out
    }
}

/**
 * HOW A BOOK STANDS, plainly (Jim, 2026-12-28: "just do the simple, logical thing"). Never opened: unread. Opened: being
 * read, as far as the place kept in it. At its last page, or marked as read by the person: read. Marked as unread: unread
 * until it is opened again. Nothing counts pages or minutes to judge whether opening a book was reading it.
 */
object Reading {
    enum class Stand(val label: String) { UNREAD("Unread"), READING("Reading"), READ("Read") }

    /** By the person's own word ([said], the book's newest rows), how far this device is in it ([percent], null when never opened) and when it was last opened ([openedAt]). */
    fun stand(said: Map<String, BookState.Row>, percent: Int?, openedAt: Long? = null): Stand {
        val read = said[BookState.READ]?.takeIf { it.value == "read" || it.value == "unread" }
        return when {
            read?.value == "read" -> Stand.READ
            percent == null -> Stand.UNREAD
            read != null && (openedAt ?: 0L) <= read.at -> Stand.UNREAD
            percent >= 100 -> Stand.READ
            else -> Stand.READING
        }
    }
}
