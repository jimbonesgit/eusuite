package com.eumeter.common

import org.json.JSONArray
import org.json.JSONObject

/**
 * THE BELL'S HISTORY, free of any platform: what a listener kept, two weeks
 * at most, 1000 items at most, an app posting the same thing again kept
 * once. The phone's euhome keeps the same shape in its bell.json; the
 * desktop's listener (eumessages desktop, which watches the notification
 * bus) keeps it with this class. Not thread-safe by itself: the keeper
 * holds one lock round it.
 */
class BellBook(private val keepMs: Long = KEEP_MS, private val max: Int = MAX) {
    /** One kept notification. [ref] = the listener's own way back to it ("conv:12", "entry:signal"), "" when none. */
    data class Item(val id: Long, val pkg: String, val title: String, val text: String, val at: Long, val app: String = "", val ref: String = "") {
        fun json(): JSONObject = JSONObject().put("id", id).put("pkg", pkg).put("title", title).put("text", text).put("at", at)
            .apply { if (app.isNotBlank()) put("app", app); if (ref.isNotBlank()) put("ref", ref) }
        companion object {
            fun of(o: JSONObject) = Item(o.optLong("id"), o.optString("pkg"), o.optString("title"), o.optString("text"), o.optLong("at"), o.optString("app"), o.optString("ref"))
        }
    }

    private val items = ArrayList<Item>()

    fun load(text: String?) {
        items.clear()
        runCatching { val a = JSONArray(text ?: return); for (i in 0 until a.length()) a.optJSONObject(i)?.let { items += Item.of(it) } }
    }

    fun toJson(): String = JSONArray().apply { items.forEach { put(it.json()) } }.toString()

    /** Keeps one; returns it (null when it says nothing). */
    fun add(pkg: String, title: String, text: String, at: Long, now: Long, app: String = "", ref: String = ""): Item? {
        if (title.isBlank() && text.isBlank()) return null
        items.removeAll { it.pkg == pkg && it.title == title.take(200) && it.text == text.take(600) }
        val id = maxOf(now, (items.maxOfOrNull { it.id } ?: 0) + 1)
        val item = Item(id, pkg, title.take(200), text.take(600), at, app, ref)
        items += item
        prune(now)
        return item
    }

    fun prune(now: Long) {
        items.removeAll { now - it.at > keepMs }
        while (items.size > max) items.removeAt(0)
    }

    /** Newest first; [from] = only those since then. */
    fun items(from: Long = 0L): List<Item> = items.filter { it.at >= from }.sortedByDescending { it.at }

    fun get(id: Long): Item? = items.firstOrNull { it.id == id }

    /** Gives one its way back; false when it isn't kept. */
    fun setRef(id: Long, ref: String): Boolean {
        val i = items.indexOfFirst { it.id == id }
        if (i < 0) return false
        items[i] = items[i].copy(ref = ref)
        return true
    }

    fun remove(ids: Collection<Long>) { items.removeAll { it.id in ids } }

    fun clear() = items.clear()

    companion object {
        const val KEEP_MS = 14 * 24 * 3_600_000L
        const val MAX = 1000

        /** "7 notifications came while you were in Work" — the one line said when only-in-the-bell ends. */
        fun afterwardTitle(count: Int, where: String): String =
            (if (count == 1) "1 notification came" else "$count notifications came") +
                (if (where.isNotBlank()) " while you were in $where" else " while they showed only in the bell")
    }
}

/**
 * THE BELL ON A COMPUTER (docs/DESKTOP_PARITY.md #2), over the family
 * sockets. eumessages desktop is the listener (it already watches the
 * session's notification bus); eumeter desktop holds every switch and shows
 * the bell as a window, as it does on the phone with euhome:
 *
 *  - [OP_BELL] `{settings}` on eumessages' socket → `{ok, json: {items, onlyInBell, since, room, listening, trouble}}`
 *    (the switches told on the way, as the phone does on every read);
 *  - [OP_SETTINGS] `{settings}` — the switches changed;
 *  - [OP_CLEAR] — the bell emptied;
 *  - [OP_OPEN] `{id}` — opened where it came from, and let go from the bell.
 *
 * And what a desktop notification says about itself ([facts]), read through
 * the same rules as the phone's ([NotifBell]).
 */
object DeskBell {
    const val OP_BELL = "bell"
    const val OP_SETTINGS = "bell-settings"
    const val OP_CLEAR = "bell-clear"
    const val OP_OPEN = "bell-open"
    const val KEY_SETTINGS = "settings"
    const val KEY_JSON = "json"

    /**
     * Present in the family's runtime folder (`$XDG_RUNTIME_DIR/eu/`) while
     * the bell holds the desktop's do-not-disturb (eumessages desktop's
     * DndHold). What must still show then — eumeter's alarms and reminders,
     * an always-through conversation — is posted critical, which a desktop's
     * do-not-disturb lets through (the phone's priority mode lets alarms through).
     */
    const val DND_HELD_FILE = "dnd-held"

    /**
     * A freedesktop notification's category ("im.received", "email.arrived",
     * "call.incoming"…) in the phone's words, so [NotifBell]'s rules read
     * both alike.
     */
    fun category(freedesktop: String?): String? {
        val c = freedesktop?.trim()?.lowercase().orEmpty()
        return when {
            c.isEmpty() -> null
            c == "call.unanswered" -> "missed_call"
            c.startsWith("call") -> "call"
            c.startsWith("email") -> "email"
            c.startsWith("im") -> "msg"
            c.startsWith("transfer") -> "progress"
            c.startsWith("device") || c.startsWith("network") || c.startsWith("presence") -> "sys"
            else -> null
        }
    }

    /**
     * The facts the rules read, from what a desktop notification carries:
     * its category hint, its urgency (2 = critical: wants the whole screen,
     * never taken), "resident" (stays: ongoing). [message] = the listener
     * knows the program as a messenger (a conversation, not merely a notice).
     */
    fun facts(pkg: String, category: String?, urgency: Int, resident: Boolean, message: Boolean, email: Boolean = false): NotifBell.Facts {
        val cat = category(category) ?: when { email -> "email"; message -> "msg"; else -> null }
        return NotifBell.Facts(pkg = pkg, category = cat, ongoing = resident, fullScreen = urgency >= 2, messagingStyle = message && !email)
    }
}
