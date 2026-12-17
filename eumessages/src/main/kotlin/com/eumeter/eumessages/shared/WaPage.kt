package com.eumeter.eumessages

import java.time.LocalDateTime
import java.time.ZoneId

/**
 * WHAT WHATSAPP'S OWN PAGE SHOWS OF ONE CHAT, MERGED WITH WHAT EUMESSAGES HOLDS (2026-12-17; Jim: "eumessages
 * still could use seeing sent … reactions still. knowing if a message is read or not"). The page (web/WaWeb.kt,
 * assets/waweb.js) reads the chat's last messages; this decides, by rule, which of them eumessages already holds
 * from a notification, which are new (the person's own words written in WhatsApp itself, a message that came while
 * eumessages wasn't listening), and what each tells about one held already (ticks, reactions, its picture).
 *
 * THE DEDUPE RULE (docs/EUMESSAGES_CLIENTS.md §3) holds both ways: a message the page shows is never written a
 * second time beside the notification's, and a notification that arrives after the page's reading lands on the
 * page's row ([twin]). The page writes a message's time to the minute, a notification to the second: the same side,
 * the same words, within [SLACK] of the page's minute, is the same message; several alike are matched in order.
 *
 * Compiled by the phone and the desktop (shared/); plain, tested.
 */
object WaPage {
    /** What the page's ticks say of one of the person's own messages. */
    const val UNKNOWN = 0; const val SENT = 1; const val DELIVERED = 2; const val READ = 3

    /** One message as the page shows it. [minute] = the time the page writes on it (ms, at the minute), -1 = unread; [pictures] = how many it shows. */
    data class Seen(
        val wid: String, val out: Boolean, val sender: String, val minute: Long, val text: String,
        val pictures: Int = 0, val ticks: Int = UNKNOWN, val reacts: String = "",
    )

    /** A message eumessages holds. [wid] = the page's own id for it, once matched. */
    data class Held(val id: Long, val wid: String?, val out: Boolean, val sender: String, val time: Long, val text: String, val media: Boolean)

    /** [matched]: index in the page's list → the held row it is; [fresh]: indexes of the ones to write down. */
    class Plan(val matched: Map<Int, Long>, val fresh: List<Int>)

    /** The page's minute and a notification's second: how far apart the same message may stand. */
    const val SLACK = 2 * 60_000L

    /** The words a picture with no caption is written down with (as a notification's picture without words is). */
    const val PICTURE = "[picture]"

    /** "[10:32, 17/12/2026] Ann: " → (the minute in [zone], "Ann"). [dayFirst] = the phone's own order of day and month, for a date either way round. */
    fun pre(pre: String, dayFirst: Boolean, zone: ZoneId): Pair<Long, String>? {
        val m = Regex("""^\[([^\]]+)]\s*(.*?):\s*$""", RegexOption.DOT_MATCHES_ALL).find(pre.trim() + " ") ?: return null
        val sender = m.groupValues[2].trim()
        val stamp = m.groupValues[1]
        val time = Regex("""(\d{1,2})[:.](\d{2})(?:[:.]\d{2})?\s*([AaPp]\.?\s?[Mm]\.?)?""").find(stamp) ?: return null
        val date = Regex("""(\d{1,4})[./\-](\d{1,2})[./\-](\d{1,4})""").find(stamp) ?: return null
        var h = time.groupValues[1].toInt(); val min = time.groupValues[2].toInt()
        val ap = time.groupValues[3].lowercase()
        if (ap.startsWith("p") && h < 12) h += 12
        if (ap.startsWith("a") && h == 12) h = 0
        val (a, b, c) = date.destructured.toList().map { it.toInt() }.let { Triple(it[0], it[1], it[2]) }
        val (y, mo, d) = when {
            date.groupValues[1].length == 4 -> Triple(a, b, c)                  // 2026-12-17
            a > 12 -> Triple(c, b, a)                                           // 17/12/2026
            b > 12 -> Triple(c, a, b)                                           // 12/17/2026
            dayFirst -> Triple(c, b, a)
            else -> Triple(c, a, b)
        }
        val year = if (y < 100) 2000 + y else y
        return runCatching { LocalDateTime.of(year, mo, d, h, min).atZone(zone).toInstant().toEpochMilli() }.getOrNull()?.let { it to sender }
    }

    private fun norm(s: String) = s.replace(Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]"), "").replace(Regex("\\s+"), " ").trim()

    /** A held line that only says "a picture": WhatsApp's "📷 Photo" in any language, or ours. */
    fun pictureLine(text: String): Boolean {
        val t = norm(text)
        return t == PICTURE || t.startsWith("📷") && t.length <= 24
    }

    /** The same words: equal, or a picture without a caption on the page against a held "📷 Photo" / [picture]. */
    fun sameWords(seen: Seen, held: Held): Boolean {
        val a = norm(seen.text); val b = norm(held.text)
        if (a.isNotEmpty() && a == b) return true
        if (seen.pictures > 0 && a.isEmpty()) return held.media || pictureLine(held.text)
        // a picture with a caption: the notification may give the caption with a "📷 " before it
        return seen.pictures > 0 && a.isNotEmpty() && b.removePrefix("📷").trim() == a
    }

    private fun near(seen: Seen, held: Held) = seen.minute < 0 || (held.time >= seen.minute - SLACK && held.time < seen.minute + 60_000 + SLACK)

    /** Which of [seen] are held already, and which are new. */
    fun plan(held: List<Held>, seen: List<Seen>): Plan {
        val byWid = held.filter { it.wid != null }.associateBy { it.wid!! }
        val taken = HashSet<Long>()
        val matched = LinkedHashMap<Int, Long>()
        val fresh = ArrayList<Int>()
        for ((i, s) in seen.withIndex()) {
            val known = byWid[s.wid]
            if (known != null) { matched[i] = known.id; taken += known.id; continue }
            // several alike (photos sent together) are matched in order: the oldest not yet taken first
            val twin = held.filter { it.wid == null && it.id !in taken && it.out == s.out && sameWords(s, it) && near(s, it) }.minByOrNull { it.time }
            if (twin != null) { matched[i] = twin.id; taken += twin.id } else fresh += i
        }
        return Plan(matched, fresh)
    }

    /**
     * The row a notification's message is, when the page wrote it down first: same side, same words (or both only
     * a picture), the page's minute holding the notification's second. Null = none; the message is new.
     */
    fun twin(fromPage: List<Held>, out: Boolean, text: String, time: Long, picture: Boolean): Held? = fromPage.firstOrNull { h ->
        h.wid != null && h.out == out && time >= h.time - 1_000 && time < h.time + 60_000 + SLACK &&
            (norm(h.text) == norm(text) || ((picture || pictureLine(text)) && (h.media || pictureLine(h.text))))
    }

    /** The page's ticks, in words: "read", "delivered", "sent", "pending". */
    fun ticks(word: String): Int = when (word) { "read" -> READ; "delivered" -> DELIVERED; "sent" -> SENT; else -> UNKNOWN }

    /** The reactions the page draws under a message, kept as "👍 2 ❤️ 1"; "" = none. */
    fun reacts(pairs: List<Pair<String, Int>>): String = pairs.filter { it.first.isNotBlank() && it.second > 0 }.joinToString(" ") { "${it.first} ${it.second}" }

    /** "👍 2 ❤️ 1" → its chips (emoji, how many). */
    fun chips(kept: String?): List<Pair<String, Int>> =
        kept.orEmpty().trim().split(' ').filter { it.isNotEmpty() }.chunked(2).mapNotNull { p -> p.getOrNull(1)?.toIntOrNull()?.let { p[0] to it } }

    /**
     * A time for a message only the page knows, so it stands in order: its minute, and a millisecond per message
     * before it in the same minute. [k] = how many of the page's messages before it carry the same minute.
     */
    fun timeOf(minute: Long, k: Int): Long = minute + k

    /**
     * The page writes no time on some messages (a picture without a caption): each takes the minute of the message
     * before it, else of the one after it; -1 where the page wrote none at all.
     */
    fun fillMinutes(seen: List<Seen>): List<Seen> {
        var last = -1L
        val forward = seen.map { s -> if (s.minute >= 0) { last = s.minute; s } else s.copy(minute = last) }
        var next = -1L
        return forward.asReversed().map { s -> if (s.minute >= 0) { next = s.minute; s } else s.copy(minute = next) }.asReversed()
    }

    /** The time "read" / "arrived" is known to have happened, when the page tells it without a clock: shown without one. */
    const val NO_CLOCK = 1L
}
