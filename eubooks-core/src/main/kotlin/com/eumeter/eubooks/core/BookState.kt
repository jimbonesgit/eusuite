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
    /** "on": the book is being read ([Reading.counts]); "off": taken off "Go on reading" at that moment; it comes back only when the book is really read after it. */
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
 * WHETHER A BOOK IS BEING READ (Jim, 2026-12-23: "you open a book once and it forces that on you"). Opening a book,
 * or leafing through a page or two of it, is looking at it. A book is being read from the sitting in which the person
 *
 *   - turned [TURNS] pages onward, or
 *   - turned at least one page onward and had it open for [MINUTES] minutes.
 *
 * That is said once, as a row ([BookState.READING] = "on"), and from then the shelf shows how far the book is and
 * offers to go on with it. "Not reading this" says "off"; reading it again says "on" again. Read and unread are the
 * person's own word ([BookState.READ]), or the last page reached while reading. Whichever was said last stands.
 *
 * Places kept before this rule (no row at all): a book at 1% or further counts as being read, one at 100% as read,
 * and one merely opened (0%) as neither.
 */
object Reading {
    const val TURNS = 3
    const val MINUTES = 2
    enum class Stand(val label: String) { UNREAD("Unread"), READING("Reading"), READ("Read") }

    /** One sitting: [turnsOn] pages turned onward, the book open for [openMs]. */
    fun counts(turnsOn: Int, openMs: Long): Boolean = turnsOn >= TURNS || (turnsOn >= 1 && openMs >= MINUTES * 60_000L)

    /** How a book stands: by what was said of it ([said], its newest rows) and how far this device is in it ([percent], null when never opened). */
    fun stand(said: Map<String, BookState.Row>, percent: Int?): Stand {
        val read = said[BookState.READ]?.takeIf { it.value == "read" || it.value == "unread" }
        val reading = said[BookState.READING]?.takeIf { it.value == "on" || it.value == "off" }
        val on = reading?.value == "on" && (read == null || reading.at > read.at)
        return when {
            on -> if ((percent ?: 0) >= 100) Stand.READ else Stand.READING
            read != null -> if (read.value == "read") Stand.READ else Stand.UNREAD
            reading != null -> Stand.UNREAD
            (percent ?: 0) >= 100 -> Stand.READ
            (percent ?: 0) >= 1 -> Stand.READING
            else -> Stand.UNREAD
        }
    }
}
