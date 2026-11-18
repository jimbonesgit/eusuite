package com.eumeter.common

import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * A REACTION READ AS A REACTION (eumessages, phone and computer, 2026-11-18).
 *
 * Messaging apps tell of a reaction the only way a notification can: as a
 * line of text in the chat — `Reacted 👍 to "see you at 6"`, `Anna reacted ❤️
 * to your message`, `Liked "…"`, `Hat mit 👍 auf „…“ reagiert`. This reads
 * such a line back into what it says: which emoji, from whom, to which
 * message (by the words it quotes, else by which side it names), and whether
 * it was taken back. The line itself is always kept as it arrived; this only
 * decides where it is SHOWN (a small chip under the message it is about).
 *
 * Pure Kotlin, no Android: the phone (eumessages) and the computer
 * (eumessages-desktop) both read with this one detector, so a reaction the
 * phone hands over the Bluetooth link as a plain `msg` line is recognised
 * there the same way. Tests: eu-common ReactionsTest.
 *
 * Strict by design: a line is a reaction only when its whole shape is one
 * (the verb, an emoji where the emoji goes, and a quoted message or a short
 * "your message"/"a photo" after it). "I liked the film" and "she reacted
 * badly to it" stay messages.
 */
object Reactions {

    /**
     * What a reaction line says.
     * [who] = the name the line itself gives ("Anna reacted…"), null = it names nobody (the message's sender is the one);
     * [you] = the line says the person themselves reacted ("You reacted…");
     * [quote] = the words of the message reacted to, as quoted (possibly cut short), null = not quoted;
     * [mine] = true: to the reader's own message ("your message"), false: to the other side's, null: not said;
     * [removed] = the reaction was taken back; [media] = it is about a picture, video or sticker rather than words.
     */
    data class Reaction(
        val emoji: String, val who: String? = null, val you: Boolean = false, val quote: String? = null,
        val mine: Boolean? = null, val removed: Boolean = false, val media: Boolean = false,
    )

    /** A message a reaction may be about. [media] = it carries a picture or other attachment. */
    data class Row(val id: Long, val text: String, val out: Boolean, val time: Long, val media: Boolean = false)

    /** One reaction as given, for [chips]: [who] as shown ("You" for the person), latest per person counts. */
    data class Given(val who: String, val emoji: String, val removed: Boolean, val time: Long, val id: Long = 0)

    /** A chip under a message: one emoji, and who gave it (in the order they did). */
    data class Chip(val emoji: String, val who: List<String>)

    // ── the shapes ──────────────────────────────────────────────────────────

    private const val WHO = "(?:(?<who>[^\\n:\"“„«]{1,60}?)\\s+)?"
    private const val E = "(?<e>[^\\s\\p{L}\\p{N}\"“”„«»‘’‚'「」]{1,16})"
    private const val REST = "(?<rest>.+?)"
    private const val END = "[.!]?\\s*$"

    private fun p(body: String): Pattern =
        Pattern.compile("^\\s*$WHO$body", Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE or Pattern.DOTALL)

    /** An emoji named in the line. Order matters only in that the first shape that fits wins. */
    private val emojiShapes = listOf(
        // English (WhatsApp, Signal, Telegram, Messenger, Google Messages)
        p("reacted\\s+(?:with\\s+)?$E(?:\\s+to\\s*:?\\s*$REST)?$END"),
        p("reacted\\s+to\\s+$REST\\s+with\\s+$E$END"),
        // German
        p("hat\\s+(?:mit\\s+)?$E\\s+(?:auf\\s*:?\\s*$REST\\s+)?reagiert$END"),
        p("hat\\s+auf\\s+$REST\\s+mit\\s+$E\\s+reagiert$END"),
        p("reagierte\\s+(?:mit\\s+)?$E(?:\\s+auf\\s*:?\\s*$REST)?$END"),
        // French
        p("a\\s+réagi\\s+(?:par\\s+|avec\\s+)?$E(?:\\s+(?:à|a|au)\\s*:?\\s*$REST)?$END"),
        p("a\\s+réagi\\s+(?:à|au)\\s+$REST\\s+(?:par|avec)\\s+$E$END"),
        // Spanish
        p("reaccion[óo]\\s+(?:con\\s+)?$E(?:\\s+(?:a|al)\\s*:?\\s*$REST)?$END"),
        p("reaccion[óo]\\s+(?:a|al)\\s+$REST\\s+con\\s+$E$END"),
        // Portuguese
        p("reagiu\\s+(?:com\\s+)?$E(?:\\s+(?:a|à|ao)\\s*:?\\s*$REST)?$END"),
        p("reagiu\\s+(?:a|à|ao)\\s+$REST\\s+com\\s+$E$END"),
        // Italian
        p("(?:ha\\s+)?reagito\\s+(?:con\\s+)?$E(?:\\s+(?:a|al|alla|allo)\\s*:?\\s*$REST)?$END"),
        p("(?:ha\\s+)?reagito\\s+(?:a|al|alla|allo)\\s+$REST\\s+con\\s+$E$END"),
        // Dutch
        p("(?:heeft\\s+)?gereageerd\\s+(?:met\\s+)?$E(?:\\s+op\\s*:?\\s*$REST)?$END"),
        p("heeft\\s+met\\s+$E\\s+op\\s+$REST\\s+gereageerd$END"),
        p("heeft\\s+met\\s+$E\\s+gereageerd(?:\\s+op\\s*:?\\s*$REST)?$END"),
        p("reageerde\\s+(?:met\\s+)?$E(?:\\s+op\\s*:?\\s*$REST)?$END"),
        // Russian
        p("отреагировал[аи]?\\s+(?:на\\s+$REST\\s+)?$E$END"),
        p("отреагировал[аи]?\\s+$E(?:\\s+на\\s*:?\\s*$REST)?$END"),
    )

    /** An emoji taken back. */
    private val removedShapes = listOf(
        p("removed\\s+(?:(?:the|their|a|an|your)\\s+)?(?:reaction\\s+)?$E(?:\\s+reaction)?\\s+from\\s+$REST$END"),
        p("hat\\s+(?:die\\s+)?reaktion\\s+$E\\s+(?:von|bei)\\s+$REST\\s+entfernt$END"),
    )

    /** iMessage tapbacks, as an Android phone receives them (Google Messages, a plain SMS app). */
    private val tapShapes = listOf(
        p("(?<tap>liked|loved|laughed at|emphasi[sz]ed|questioned|disliked)\\s+$REST$END"),
        p("(?<tap>a aimé|a adoré|a ri de|n['’]a pas aimé|a mis en évidence|a mis en doute)\\s+$REST$END"),
        p("(?<tap>le gustó|le encantó|se rió de|no le gustó|enfatizó|cuestionó)\\s+$REST$END"),
        p("(?<tap>curtiu|amou|riu de|não curtiu|enfatizou|questionou)\\s+$REST$END"),
        p("(?<tap>gefällt|hat gelacht über|mag nicht|hat hervorgehoben|hat infrage gestellt)\\s+$REST$END"),
    )
    private val tapRemovedShapes = listOf(
        p("removed\\s+an?\\s+(?<tap>like|heart|laugh|exclamation(?:\\s+mark)?|emphasis|question\\s+mark|dislike)\\s+from\\s+$REST$END"),
    )

    private fun tapEmoji(word: String): String? {
        val w = word.lowercase()
        return when {
            w.startsWith("dislike") || w.contains("pas aimé") || w.contains("no le gustó") || w.contains("não curtiu") || w.contains("mag nicht") -> "👎"
            w.startsWith("like") || w == "a aimé" || w == "le gustó" || w == "curtiu" || w == "gefällt" -> "👍"
            w.startsWith("love") || w == "heart" || w == "a adoré" || w == "le encantó" || w == "amou" -> "❤️"
            w.startsWith("laugh") || w == "a ri de" || w == "se rió de" || w == "riu de" || w.contains("gelacht") -> "😂"
            w.startsWith("emphasi") || w.startsWith("exclamation") || w.contains("évidence") || w.startsWith("enfatiz") || w.contains("hervorgehoben") -> "‼️"
            w.startsWith("question") || w.contains("doute") || w.startsWith("cuestion") || w.startsWith("questionou") || w.contains("infrage") -> "❓"
            else -> null
        }
    }

    // ── what a line points at ───────────────────────────────────────────────

    private const val OPEN = "\"“„«‘‚'「『"
    private const val CLOSE = "\"”“»’‘'」』"

    /** "I reacted…", "she liked…": a sentence about somebody, not a notification line. */
    private val pronouns = setOf(
        "i", "we", "he", "she", "they", "it", "someone", "everyone", "nobody", "ich", "wir", "er", "es", "je", "il", "elle", "on", "nous",
        "ils", "elles", "yo", "él", "ella", "nosotros", "eu", "ele", "nós", "io", "lui", "lei", "noi", "ik", "hij", "zij", "wij", "я", "он", "она", "мы",
    )
    private val youWords = setOf("you", "du", "vous", "tú", "tu", "você", "jij", "je", "вы", "ты", "u")

    private val possessive = setOf(
        "your", "yours", "deine", "dein", "deinen", "deinem", "ihre", "ihren", "votre", "ton", "ta", "tu", "tus", "sua", "tua", "teu", "seu",
        "tuo", "tuoi", "je", "jouw", "uw", "ваше", "ваш", "вашу", "твоё", "твое", "твой", "твою",
    )
    private val mediaNouns = setOf(
        "photo", "picture", "pic", "image", "video", "gif", "sticker", "foto", "bild", "imagen", "imagem", "immagine", "afbeelding", "vídeo", "vidéo",
        "фото", "видео", "стикер", "figurinha", "autocollant",
    )
    private val nouns = mediaNouns + setOf(
        "message", "msg", "attachment", "voice", "audio", "link", "file", "comment", "post", "story", "location", "poll", "contact", "document", "note",
        "nachricht", "sprachnachricht", "anhang", "datei", "beitrag", "mensaje", "mensagem", "messaggio", "bericht", "сообщение", "pièce", "nota",
    )

    private val articles = possessive + setOf("a", "an", "un", "une", "una", "um", "uma", "ein", "eine", "einen", "einem")

    private class Aim(val quote: String?, val mine: Boolean?, val media: Boolean)

    /**
     * What the words after the verb point at: a quoted message, or a short
     * object naming a message ("your message", "a photo"). Null = not the
     * shape of a reaction. [strict] (tapbacks, whose verbs are everyday
     * words): the quote must be the whole of it.
     */
    private fun aim(rest: String?, strict: Boolean): Aim? {
        if (rest.isNullOrBlank()) return if (strict) null else Aim(null, null, false)
        val r = rest.trim().trimStart(':').trim()
        // a quote, opened at the start or after a space or colon
        val i = r.indices.firstOrNull { k -> r[k] in OPEN && (k == 0 || r[k - 1].isWhitespace() || r[k - 1] == ':') }
        if (i != null) {
            val before = r.substring(0, i).trim().trimEnd(':').trim()
            val after = r.substring(i + 1)
            val j = after.indices.lastOrNull { after[it] in CLOSE }
            val inner: String; val trailing: String
            if (j != null && j > 0) { inner = after.substring(0, j); trailing = after.substring(j + 1).trim() } else { inner = after; trailing = "" }
            val cut = j == null || j == 0
            if (trailing.isNotEmpty() && trailing.any { it.isLetterOrDigit() }) return null
            if (strict && (before.isNotEmpty() || (cut && !inner.trimEnd().endsWith("…") && !inner.trimEnd().endsWith("...")))) return null
            if (before.isNotEmpty() && !objectPhrase(before)) return null
            val q = inner.trim()
            if (q.isEmpty()) return null
            val bw = words(before)
            return Aim(q, if (bw.any { it in possessive }) true else null, bw.any { it in mediaNouns })
        }
        if (!objectPhrase(r)) return null
        val w = words(r)
        // an everyday verb ("Loved…") takes only the tapback's own short object: "an image", "your message"
        if (strict && (w.size > 3 || w.first() !in articles)) return null
        return Aim(null, if (w.any { it in possessive }) true else null, w.any { it in mediaNouns })
    }

    private fun words(s: String) = s.lowercase().trimEnd('.', '!', ':', '…').split(Regex("[\\s’']+")).filter { it.isNotEmpty() }

    /** "your message", "a photo", "deine Nachricht": at most five words, one of them a message noun. */
    private fun objectPhrase(s: String): Boolean {
        val w = words(s)
        return w.isNotEmpty() && w.size <= 5 && w.any { word -> nouns.any { n -> word == n || word == n + "s" || (word.startsWith(n) && word.length <= n.length + 3) } }
    }

    private fun group(m: Matcher, name: String): String? = runCatching { m.group(name) }.getOrNull()

    /** The name the line gives; null = names nobody; "" = not a notification line (a pronoun speaking). */
    private fun person(who: String?): String? {
        val w = who?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val parts = w.split(Regex("\\s+"))
        if (parts.size > 4 || parts.last().lowercase() in pronouns) return ""
        return w
    }

    /** The emoji, if [s] is one (or a few): no letters, digits or spaces, and at least one picture character. */
    fun isEmoji(s: String): Boolean {
        val t = s.trim()
        if (t.isEmpty() || t.length > 16) return false
        var any = false
        var i = 0
        while (i < t.length) {
            val cp = t.codePointAt(i)
            if (Character.isLetterOrDigit(cp) || Character.isWhitespace(cp)) return false
            if (cp >= 0x2190 || cp == 0x203C || cp == 0x2049 || cp == 0xA9 || cp == 0xAE) any = true
            i += Character.charCount(cp)
        }
        return any
    }

    /** Reads [text] as a reaction, or null when it is an ordinary message. */
    fun detect(text: String): Reaction? {
        val t = text.trim()
        if (t.isEmpty() || t.length > 600) return null
        for ((shapes, removed, tap) in listOf(Triple(emojiShapes, false, false), Triple(removedShapes, true, false), Triple(tapShapes, false, true), Triple(tapRemovedShapes, true, true))) {
            for (shape in shapes) {
                val m = shape.matcher(t)
                if (!m.matches()) continue
                val emoji = if (tap) tapEmoji(group(m, "tap") ?: "") else group(m, "e")?.trim()?.trimEnd('.', '!', ',', ':', ';')?.takeIf { isEmoji(it) }
                if (emoji == null) continue
                val who = person(group(m, "who"))
                if (who == "") continue
                val aim = aim(group(m, "rest"), strict = tap && !removed) ?: continue
                val you = who != null && who.lowercase() in youWords
                return Reaction(emoji.trim(), who = if (you) null else who, you = you, quote = aim.quote, mine = aim.mine, removed = removed, media = aim.media)
            }
        }
        return null
    }

    // ── which message it is about ───────────────────────────────────────────

    private fun norm(s: String) = s.lowercase().replace(Regex("\\s+"), " ").trim().trimEnd('…').removeSuffix("...").trim()
    private fun looksMedia(r: Row) = r.media || r.text.startsWith("[picture") || r.text.startsWith("[video") || r.text == "[media]"

    /**
     * The message [r] is about, among [earlier] (the conversation's messages,
     * reactions left out), or null when it cannot be told. A quote decides
     * when it matches (whole words first, then a message the quote was cut
     * from, then one it is part of; the side it names breaks a tie; newest
     * wins), and a quote that matches nothing points at nothing — better a
     * line in the chat than a chip under the wrong message. Without a quote:
     * the newest message of the side it names — "your message" is the
     * person's own — and otherwise of the side opposite the one reacting.
     * [reactorOut] = the reaction row is the person's own.
     */
    fun target(r: Reaction, reactorOut: Boolean, time: Long, earlier: List<Row>): Long? {
        val pool = earlier.filter { it.time <= time + 60_000 }.ifEmpty { earlier }
        val side = r.mine ?: !(reactorOut || r.you)
        val q = r.quote?.let(::norm)?.takeIf { it.isNotEmpty() }
        if (q != null) {
            var best: Row? = null; var bestScore = 0.0
            for (row in pool) {
                val t = norm(row.text)
                if (t.isEmpty()) continue
                var s = when {
                    t == q -> 3.0
                    t.startsWith(q) && q.length >= 3 -> 2.0
                    q.length >= 4 && t.contains(q) -> 1.0
                    else -> 0.0
                }
                if (s == 0.0) continue
                if (row.out == side) s += 0.5
                if (s > bestScore || (s == bestScore && (best == null || row.time >= best.time))) { best = row; bestScore = s }
            }
            return best?.id
        }
        val onSide = pool.filter { it.out == side }
        val pick = if (r.media) onSide.filter(::looksMedia).maxByOrNull { it.time } ?: onSide.maxByOrNull { it.time } else onSide.maxByOrNull { it.time }
        return pick?.id
    }

    /** A whole conversation's rows, oldest first: each reaction row's id → (its emoji, the message it is about or null). */
    fun resolveAll(rows: List<Row>): Map<Long, Pair<String, Long?>> {
        val out = LinkedHashMap<Long, Pair<String, Long?>>()
        val seen = ArrayList<Row>()
        for (row in rows) {
            val r = detect(row.text)
            if (r == null) { seen += row; continue }
            out[row.id] = r.emoji to target(r, row.out, row.time, seen)
        }
        return out
    }

    /** Who a reaction row is from, as a chip names them: the person ("You"), the name the line gives, else the row's sender. */
    fun given(text: String, sender: String, out: Boolean, time: Long, id: Long = 0, emoji: String? = null): Given? {
        val r = detect(text) ?: return null
        val who = if (out || r.you) "You" else r.who ?: sender
        return Given(who, emoji ?: r.emoji, r.removed, time, id)
    }

    /** The chips under one message: each person's latest reaction counts (a taken-back one counts as none), grouped by emoji. */
    fun chips(given: List<Given>): List<Chip> {
        val latest = LinkedHashMap<String, Given>()
        for (g in given.sortedWith(compareBy({ it.time }, { it.id }))) {
            val k = g.who.trim().lowercase()
            if (g.removed) latest.remove(k) else { latest.remove(k); latest[k] = g }
        }
        val by = LinkedHashMap<String, MutableList<String>>()
        for (g in latest.values) by.getOrPut(g.emoji) { ArrayList() } += g.who
        return by.map { (e, w) -> Chip(e, w) }
    }
}
