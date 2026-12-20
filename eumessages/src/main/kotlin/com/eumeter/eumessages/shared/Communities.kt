package com.eumeter.eumessages

/**
 * COMMUNITIES, ONE RULE FOR BOTH APPS: which community a group belongs to, from what its notification holds, and how
 * the inbox shows it: a headed section per community with its groups under it.
 *
 * A notification has no field named "community". What an app may write: the group's name with the community before it
 * ("School: Parents"), or the community in the line under the title (Android's sub text, else the summary text), or a
 * second, longer title. Until 2026-12-20 only the first was read, so a group named plainly, its community under it,
 * was never filed.
 */
object Communities {
    /** A group's title read as "community, then group". */
    data class Community(val community: String, val group: String, val announcements: Boolean)

    private val separators = listOf(" › ", " > ", ": ")
    private val announcementWords = setOf("announcements", "ankündigungen", "annonces", "anuncios", "avisos", "annunci", "aankondigingen", "mededelingen")

    /** "Community: Group" (or with › between): both parts, or null when the title is not of that form. */
    fun parse(title: String): Community? {
        for (sep in separators) {
            val i = title.indexOf(sep)
            if (i <= 0) continue
            val a = title.substring(0, i).trim(); val b = title.substring(i + sep.length).trim()
            if (a.isEmpty() || b.isEmpty()) continue
            return Community(a, b, b.lowercase() in announcementWords)
        }
        return null
    }

    private val count = Regex("""^\(?\d+\)?$|\b\d+\s+(new|unread|message|messages|chat|chats|neue|nachricht|nachrichten|nouveaux?|messages?|mensajes|mensagens|messaggi|berichten)\b""", RegexOption.IGNORE_CASE)
    private val address = Regex("""^\+?[\d\s().-]{6,}$|\S+@\S+\.\S+""")

    /**
     * The community named in the line under a group's title, when that line can be one: not the group's or the app's own
     * name, not a count ("3 new messages"), not a number or a mail address (an account), not a person speaking.
     */
    fun under(title: String, line: String, app: String = "", speakers: Collection<String> = emptyList()): String? {
        val l = line.trim()
        return l.takeIf {
            it.isNotEmpty() && it.length <= 80 && '\n' !in it && !it.equals(title.trim(), ignoreCase = true) && !it.equals(app, ignoreCase = true) &&
                !count.containsMatchIn(it) && !address.containsMatchIn(it) && speakers.none { s -> s.equals(it, ignoreCase = true) }
        }
    }

    /**
     * The line to keep as "under the title", from all a notification holds, best first: its sub text, its summary text,
     * and its other title when that one reads "Community: this group". "" = it says nothing of the kind.
     */
    fun line(title: String, subText: String, summary: String, otherTitle: String, app: String = "", speakers: Collection<String> = emptyList()): String {
        if (subText.isNotBlank()) return subText.trim()
        under(title, summary, app, speakers)?.let { return it }
        return parse(otherTitle)?.takeIf { it.group.equals(title.trim(), ignoreCase = true) }?.community.orEmpty()
    }

    /**
     * The community to file a group under, or null (the person can still group it by hand).
     * - Its title reads "Community: Group", and something confirms the first part is a community rather than a colon in a
     *   name: it is the announcements group, the line under it says the same, or another group has the same first part.
     * - Or the line under the title names one ([under]), unless the same line also stands under a chat of two
     *   ([aloneLines]): then it is the account the app is signed in to, not a community.
     */
    fun fileUnder(title: String, context: String, otherGroupTitles: Collection<String>, aloneLines: Collection<String> = emptyList(), app: String = "", speakers: Collection<String> = emptyList()): String? {
        val named = under(title, context, app, speakers)?.takeIf { l -> aloneLines.none { it.trim().equals(l, ignoreCase = true) } }
        val c = parse(title) ?: return named
        if (c.announcements || context.trim().equals(c.community, ignoreCase = true) || otherGroupTitles.any { parse(it)?.community == c.community }) return c.community
        return named
    }

    /** A conversation as held, for [fileAll]. */
    class Kept(val id: Long, val title: String, val context: String, val group: Boolean)

    /** One app's conversations as they are held, filed by the rule above: group → community. (What was stored before the line under the title counted.) */
    fun fileAll(held: List<Kept>, app: String = ""): Map<Long, String> {
        val groups = held.filter { it.group }
        val alone = held.filter { !it.group && it.context.isNotBlank() }.map { it.context }.toSet()
        return buildMap {
            for (g in groups) fileUnder(g.title, g.context, groups.filter { it !== g }.map { it.title }, alone, app)?.let { put(g.id, it) }
        }
    }

    /** The line under the title out of a notification's kept description ("sub text: …", "summary text: …" a line). */
    fun lineOf(title: String, raw: String, app: String = ""): String {
        fun f(k: String) = raw.lineSequence().firstOrNull { it.startsWith("$k: ") }?.substringAfter(": ").orEmpty()
        return line(title, f("sub text"), f("summary text"), f("conversation title").ifEmpty { f("title") }, app)
    }

    // ── in the list ─────────────────────────────────────────────────────────

    /** What the list draws: a row as it was, or a community with its groups ([items], in the list's own order). */
    sealed interface Block<out T> {
        data class One<T>(val item: T) : Block<T>
        data class Section<T>(val app: String, val name: String, val items: List<T>) : Block<T>
    }

    /** Groups shown at once under a community; the rest behind "N more". */
    const val SHOWN = 4

    /**
     * [items] (newest first) with each community's groups together under it, where its newest group stood. [of] = (app,
     * community) of a row, null for everything else: that keeps its place.
     */
    fun <T> arrange(items: List<T>, of: (T) -> Pair<String, String>?): List<Block<T>> {
        val by = LinkedHashMap<Pair<String, String>, MutableList<T>>()
        for (i in items) of(i)?.let { by.getOrPut(it) { ArrayList() } += i }
        val done = HashSet<Pair<String, String>>()
        return buildList {
            for (i in items) {
                val c = of(i)
                if (c == null) add(Block.One(i)) else if (done.add(c)) add(Block.Section(c.first, c.second, by.getValue(c)))
            }
        }
    }

    fun head(name: String): String = "Community · $name"
}
