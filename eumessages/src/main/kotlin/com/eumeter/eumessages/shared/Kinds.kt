package com.eumeter.eumessages

import com.eumeter.common.Reactions

/**
 * SENT AND REACTIONS, beside Pictures, Links, Files and Kept (Jim, 2026-12-20: "reactions, sent, and communitys are
 * nowhere to be found contrary to your claims"): everything of the person's own that is held, and every reaction held,
 * across every conversation, newest first. One set of queries and words for the phone and the computer.
 */
object Kinds {
    const val SENT = "sent"
    const val REACTIONS = "reactions"
    /** The chips, in order. Sent and Reactions stand there as soon as there are messages; the others once there are any. */
    val all = listOf(SENT to "Sent", REACTIONS to "Reactions", "pictures" to "Pictures", "links" to "Links", "files" to "Files", "starred" to "Kept")
    fun always(kind: String) = kind == SENT || kind == REACTIONS
    /** Read at first, and how many more each time the list nears its end: nothing is cut off without a way on. */
    const val PAGE = 200

    /** A message of the person's own, and the conversation it went to. [note] = how it stands when it did not simply go ("Not sent"). */
    data class Sent(val id: Long, val conv: Long, val pkg: String, val to: String, val text: String, val time: Long, val note: String = "")

    /**
     * One reaction. [about] = the words of the message it is about, null when that message is not held; [line] = what the
     * app's notification said, word for word. [at] = the message to open the conversation at.
     */
    data class Reaction(
        val id: Long, val conv: Long, val pkg: String, val title: String, val emoji: String, val who: String, val takenBack: Boolean,
        val about: String?, val aboutWho: String, val line: String, val time: Long, val at: Long,
    ) {
        /** "Ana reacted 👍", "You took back ❤️"; a reaction from WhatsApp's page names nobody: "Reacted 👍". */
        val says: String get() = when {
            who.isEmpty() -> "Reacted $emoji"
            takenBack -> "$who took back $emoji"
            else -> "$who reacted $emoji"
        }
        /** What it is about: the message's words when held, else the line as it came. */
        val of: String get() = if (about != null) "to ${if (aboutWho == "You") "your" else if (aboutWho.isEmpty()) "the" else "$aboutWho's"} message: $about" else line
    }

    /** (id, conv, app, title, text, time, state, has media). [state] = the store's own column for how a message went. */
    fun sentSql(state: String, clause: String, max: Int) =
        "SELECT m.id, m.conv, c.pkg, c.title, m.text, m.time, m.$state, m.media IS NOT NULL FROM msg m JOIN conv c ON c.id=m.conv " +
            "WHERE m.out=1 AND m.react IS NULL AND m.call IS NULL$clause ORDER BY m.time DESC, m.id DESC LIMIT $max"

    /** (id, conv, app, title, text, time, out, sender, emoji, target id, target text, target out, target sender, target has media). */
    fun reactionSql(clause: String, max: Int) =
        "SELECT m.id, m.conv, c.pkg, c.title, m.text, m.time, m.out, m.sender, m.react, t.id, t.text, t.out, t.sender, t.media IS NOT NULL " +
            "FROM msg m JOIN conv c ON c.id=m.conv LEFT JOIN msg t ON t.id=m.react_to AND t.conv=m.conv AND t.react IS NULL " +
            "WHERE m.react IS NOT NULL$clause ORDER BY m.time DESC, m.id DESC LIMIT $max"

    /**
     * (id, conv, app, title, text, time, out, sender, what the page draws, has media): messages WhatsApp's own page showed
     * with reactions under them. The page gives no name and no time, so each stands at its message's time.
     */
    fun pageSql(clause: String, max: Int) =
        "SELECT m.id, m.conv, c.pkg, c.title, m.text, m.time, m.out, m.sender, m.wreact, m.media IS NOT NULL FROM msg m JOIN conv c ON c.id=m.conv " +
            "WHERE m.wreact IS NOT NULL AND m.wreact!=''$clause ORDER BY m.time DESC, m.id DESC LIMIT $max"

    /** "Not sent", "Sending…", "Handed to WhatsApp": only where the message did not simply go. */
    fun note(state: Int, app: String): String = when (state) { 1 -> "Sending"; 2 -> "Not sent"; 3 -> "Handed to $app"; else -> "" }

    private fun words(text: String, media: Boolean) = text.replace('\n', ' ').trim().let { if (it.isEmpty() || it == "[picture]") (if (media || it.isNotEmpty()) "a picture" else it) else it }

    fun sent(id: Long, conv: Long, pkg: String, to: String, text: String, time: Long, state: Int, media: Boolean, app: String) =
        Sent(id, conv, pkg, to, words(text, media).let { if (it == "a picture") "A picture" else it }, time, note(state, app))

    /** A row an app's line was read into. [target] null = the message it is about is not held: nothing is lost, the line says what there is. */
    fun fromLine(
        id: Long, conv: Long, pkg: String, title: String, text: String, time: Long, out: Boolean, sender: String, emoji: String,
        target: Long?, targetText: String?, targetOut: Boolean, targetSender: String?, targetMedia: Boolean,
    ): Reaction {
        val read = Reactions.detect(text)
        val you = out || read?.you == true
        return Reaction(
            id, conv, pkg, title, emoji, who = if (you) "You" else sender.ifBlank { read?.who ?: title }, takenBack = read?.removed == true,
            about = target?.let { words(targetText.orEmpty(), targetMedia) }, aboutWho = if (target == null) "" else if (targetOut) "You" else targetSender.orEmpty(),
            line = text, time = time, at = target ?: id,
        )
    }

    /** What WhatsApp's page drew under a message, less what a notification's line already told of ([told]). */
    fun fromPage(id: Long, conv: Long, pkg: String, title: String, text: String, time: Long, out: Boolean, sender: String, drawn: String, media: Boolean, told: Set<Pair<Long, String>>): List<Reaction> =
        WaPage.chips(drawn).filter { (e, _) -> (id to e) !in told }.map { (e, n) ->
            Reaction(id, conv, pkg, title, if (n > 1) "$e $n" else e, "", false, words(text, media), if (out) "You" else sender, "", time, id)
        }

    fun together(lines: List<Reaction>, page: List<Reaction>, max: Int): List<Reaction> = (lines + page).sortedWith(compareByDescending<Reaction> { it.time }.thenByDescending { it.id }).take(max)

    // ── why there may be more than is shown ─────────────────────────────────

    /**
     * The one line over Sent and Reactions, plain. [offer] = an app that could be linked and isn't ("WhatsApp"), null =
     * none, or the person has put the offer away: then the line stands only where the list is empty.
     */
    fun why(kind: String, empty: Boolean, offer: String?): String? {
        val what = if (kind == SENT) "Held here: what you send from eumessages, and what an app lists of yours in its notifications."
            else "Held here: the reactions an app tells of in its notifications."
        return when {
            offer != null -> "$what With $offer linked, the chats you open here bring the rest."
            empty -> what
            else -> null
        }
    }

    fun nothing(kind: String) = if (kind == SENT) "Nothing of yours is held yet." else "No reactions are held yet."
}
