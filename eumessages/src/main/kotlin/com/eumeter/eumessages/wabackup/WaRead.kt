package com.eumeter.eumessages.wabackup

/**
 * WHAT A WHATSAPP BACKUP HOLDS, read from its database (opened read-only by the caller; MSG-3). Pure Kotlin over
 * [WaSql], so the phone reads it through Android's SQLite and the tests through a JDBC driver, by the same code.
 *
 * Tables and columns, as the open WhatsApp-Chat-Exporter (KnugiHK, android_handler.py) reads the current schema:
 * `message` (_id, chat_row_id, from_me, timestamp in ms, text_data, message_type, sender_jid_row_id), `chat` (_id,
 * jid_row_id, subject), `jid` (_id, raw_string), `message_quoted` (message_row_id, text_data), `message_media`
 * (message_row_id, file_path, mime_type), `message_add_on` (_id, chat_row_id, from_me, sender_jid_row_id,
 * parent_message_row_id, timestamp) with `message_add_on_reaction` (message_add_on_row_id, reaction). Every table
 * past `message`, `chat` and `jid` is optional: one that is missing (an older WhatsApp) is simply not read.
 * WhatsApp changes this schema when it likes; a backup that lacks the three main tables is refused plainly.
 */
interface WaSql {
    fun tables(): Set<String>
    fun columns(table: String): Set<String>
    fun each(sql: String, args: Array<String> = emptyArray(), row: (WaRow) -> Unit)
}
interface WaRow { fun long(i: Int): Long?; fun str(i: Int): String? }

object WaRead {
    class Unreadable(why: String) : Exception(why)

    /** One chat: [jid] as WhatsApp writes it ("447700900123@s.whatsapp.net", "1203…@g.us"); [subject] = a group's name. */
    data class Chat(val row: Long, val jid: String, val subject: String?) {
        val group get() = jid.endsWith("@g.us")
        /** The number of a one-to-one chat, "+447700900123"; null for a group or an id that is not a number. */
        val number get() = numberOf(jid)
    }

    /** One message. [sender] = the writer's jid in a group (null for the person's own, or a one-to-one chat). */
    data class Msg(
        val row: Long, val fromMe: Boolean, val time: Long, val text: String?, val type: Int, val sender: String?,
        val quote: String?, val mediaPath: String?, val mime: String?,
    )

    /** A reaction to message [parent] (a row of `message`); [emoji] empty = taken back. */
    data class Reaction(val parent: Long, val fromMe: Boolean, val sender: String?, val time: Long, val emoji: String)

    fun numberOf(jid: String?): String? {
        if (jid == null || !jid.endsWith("@s.whatsapp.net")) return null
        val user = jid.substringBefore('@').substringBefore('.').substringBefore(':')
        return if (user.isNotEmpty() && user.all { it.isDigit() }) "+$user" else null
    }

    fun check(sql: WaSql) {
        val t = sql.tables()
        if (!t.containsAll(listOf("message", "chat", "jid"))) throw Unreadable("This WhatsApp backup's database is laid out in a way eumessages doesn't know yet.")
    }

    /** Every chat that holds messages, the most recently active first (never A–Z). The status updates' list is not a chat. */
    fun chats(sql: WaSql): List<Chat> = buildList {
        val subject = if ("subject" in sql.columns("chat")) "c.subject" else "NULL"
        sql.each(
            "SELECT c._id, j.raw_string, $subject FROM chat c JOIN jid j ON j._id=c.jid_row_id " +
                "WHERE j.raw_string IS NOT NULL AND j.raw_string!='status@broadcast' " +
                "AND EXISTS(SELECT 1 FROM message m WHERE m.chat_row_id=c._id) " +
                "ORDER BY (SELECT MAX(timestamp) FROM message m WHERE m.chat_row_id=c._id) DESC",
        ) { r -> add(Chat(r.long(0) ?: return@each, r.str(1) ?: return@each, r.str(2)?.takeIf { it.isNotBlank() })) }
    }

    /** A chat's messages, oldest first. */
    fun messages(sql: WaSql, chat: Long): List<Msg> {
        val t = sql.tables()
        val quoted = "message_quoted" in t
        val media = "message_media" in t
        val q = StringBuilder("SELECT m._id, m.from_me, m.timestamp, m.text_data, m.message_type, sj.raw_string, ")
            .append(if (quoted) "q.text_data, " else "NULL, ")
            .append(if (media) "mm.file_path, mm.mime_type " else "NULL, NULL ")
            .append("FROM message m LEFT JOIN jid sj ON sj._id=m.sender_jid_row_id ")
        if (quoted) q.append("LEFT JOIN message_quoted q ON q.message_row_id=m._id ")
        if (media) q.append("LEFT JOIN message_media mm ON mm.message_row_id=m._id ")
        q.append("WHERE m.chat_row_id=? ORDER BY m.timestamp, m._id")
        val seen = HashSet<Long>()
        return buildList {
            sql.each(q.toString(), arrayOf(chat.toString())) { r ->
                val row = r.long(0) ?: return@each
                if (!seen.add(row)) return@each       // one row per message, whatever a join doubled
                val fromMe = (r.long(1) ?: 0L) != 0L
                add(Msg(row, fromMe, r.long(2) ?: 0L, r.str(3), (r.long(4) ?: 0L).toInt(), if (fromMe) null else r.str(5), r.str(6), r.str(7), r.str(8)))
            }
        }
    }

    /** A chat's reactions, oldest first (the newest per person is the one that stands). */
    fun reactions(sql: WaSql, chat: Long): List<Reaction> {
        val t = sql.tables()
        if ("message_add_on" !in t || "message_add_on_reaction" !in t) return emptyList()
        return buildList {
            sql.each(
                "SELECT a.parent_message_row_id, a.from_me, j.raw_string, a.timestamp, r.reaction FROM message_add_on a " +
                    "JOIN message_add_on_reaction r ON r.message_add_on_row_id=a._id LEFT JOIN jid j ON j._id=a.sender_jid_row_id " +
                    "WHERE a.chat_row_id=? ORDER BY a.timestamp, a._id", arrayOf(chat.toString()),
            ) { r -> add(Reaction(r.long(0) ?: return@each, (r.long(1) ?: 0L) != 0L, r.str(2), r.long(3) ?: 0L, r.str(4).orEmpty())) }
        }
    }

    /**
     * The words a message is shown with: its text; a picture, video, voice message or file as a line naming it
     * (the files sit in WhatsApp's own Media folders, beside the backup: referred to, not copied) with its caption
     * under it; a reply with the words it answers on a "↩" line above it (as Signal's quotes are shown). Null =
     * nothing to show (WhatsApp's own lines: "X joined", a call, a changed number).
     */
    fun words(m: Msg): String? {
        val text = m.text?.takeIf { it.isNotBlank() }
        val media = m.mediaPath?.takeIf { it.isNotBlank() }?.let { mediaLine(it, m.mime) }
        val body = listOfNotNull(media, text).joinToString("\n").ifEmpty { return null }
        val quote = m.quote?.takeIf { it.isNotBlank() }?.replace('\n', ' ')?.let { if (it.length > 80) it.take(79) + "…" else it }
        return if (quote != null) "↩ “$quote”\n$body" else body
    }

    /** The words the same message carries when a notification brought it: what a match is made on (no quote, no file line). */
    fun matchWords(m: Msg): String? = m.text?.takeIf { it.isNotBlank() } ?: m.mediaPath?.let { mediaLine(it, m.mime) }

    fun mediaLine(path: String, mime: String?): String {
        val name = path.substringAfterLast('/')
        val kind = mime.orEmpty().substringBefore('/').lowercase()
        return when (kind) {
            "image" -> "[picture: $name]"
            "video" -> "[video: $name]"
            "audio" -> "[audio: $name]"
            else -> "[attachment: $name]"
        }
    }

    /** What kind of file a backup's path names, by its ending. */
    fun fileKind(ref: String): WaMedia.Kind {
        val ext = ref.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "jpg", "jpeg", "png", "webp", "gif", "heic" -> WaMedia.Kind.PICTURE
            "mp4", "3gp", "mkv", "mov", "webm" -> WaMedia.Kind.VIDEO
            "opus", "ogg", "m4a", "aac", "mp3", "amr", "wav" -> WaMedia.Kind.AUDIO
            else -> WaMedia.Kind.OTHER
        }
    }

    /** [words] without the line naming the file ("[picture: …]"), for when the file itself is shown. */
    fun withoutFileLine(text: String): String {
        val lines = text.split('\n')
        val i = lines.indexOfFirst { it.startsWith("[") && it.endsWith("]") && ": " in it }
        return if (i < 0) text else lines.filterIndexed { j, _ -> j != i }.joinToString("\n")
    }
}
