package com.eumeter.desk

import org.json.JSONObject

/**
 * EUSHELL, THE FAMILY'S GNOME EXTENSION (eushell/), asked to hold an owner's
 * page window over its host's page (docs/SHARED_TABS.md). Both sides ask,
 * each for its own window, with the lending's lease as the key only they
 * two know; eushell does nothing until both have. Not installed, off, or
 * another desktop: every call answers false, and tabs are shown another way.
 */
object EuShell {
    const val NAME = "com.eumeter.eushell"
    const val PATH = "/com/eumeter/eushell"
    private val bus by lazy { BusLine() }

    private fun say(o: JSONObject): Boolean =
        runCatching { bus.ask(NAME, PATH, NAME, "Say", o.toString())?.let { JSONObject(it).optBoolean("ok") } == true }.getOrDefault(false)

    /** It is there and would listen to this program. */
    fun here(): Boolean = say(JSONObject().put("op", "hello"))

    /** The owner: my window [window] may be laid where the holder of [key] says. */
    fun lend(key: String, window: Long): Boolean = say(JSONObject().put("op", "lend").put("key", key).put("window", window))

    /** The host: the page lent under [key] stands here in my window [TabWire.Place.window]. */
    fun host(key: String, at: TabWire.Place): Boolean = say(at.write(JSONObject().put("op", "host").put("key", key)))

    /** The same, [focus]: the page takes the keyboard as it is shown (the person chose its tab). */
    fun host(key: String, at: TabWire.Place, focus: Boolean): Boolean = say(at.write(JSONObject().put("op", "host").put("key", key)).put("focus", focus))

    /** Either: over; the page's window is an ordinary one again. */
    fun drop(key: String) { say(JSONObject().put("op", "drop").put("key", key)) }

    private fun ask(o: JSONObject): JSONObject? =
        runCatching { bus.ask(NAME, PATH, NAME, "Say", o.toString())?.let { JSONObject(it) }?.takeIf { it.optBoolean("ok") } }.getOrNull()

    /**
     * The family app whose window is under the pointer now, or null (none, or no eushell): where a tab pulled out
     * of a strip was let go. The desktop carries no drag between a program on XWayland and one on Wayland; this does.
     */
    fun under(): String? = ask(JSONObject().put("op", "under"))?.optString("app")?.takeIf { it.isNotEmpty() && it != "null" }

    /**
     * Where in eubrowser's window eusafe was asked from just now (docs/EUSAFE.md §14.63), once; null: nowhere known. Only
     * eubrowser can have said it, of its own window in front. An eushell before 11, which runs until the next log-in, knows
     * only the pointer: that, where it is over eubrowser.
     */
    fun from(): PopPlace.Edge? {
        val a = raw(JSONObject().put("op", "from"), 400) ?: return null
        if (a.optBoolean("ok")) return PopPlace.Edge(a.optInt("x"), a.optInt("y"), a.optBoolean("end"))
        if (a.optString("error") != "bad key") return null
        return raw(JSONObject().put("op", "under"), 400)?.takeIf { it.optString("app") == "eubrowser" }?.let { PopPlace.Edge(it.optInt("x") + 20, it.optInt("y") + 20, true) }
    }

    /** One of the family's windows on this desktop (euhome's view). */
    data class Win(val app: String, val title: String, val id: String, val minimized: Boolean, val guest: Boolean)

    fun windows(): List<Win> = ask(JSONObject().put("op", "windows"))?.optJSONArray("windows")?.let { a ->
        (0 until a.length()).map { a.getJSONObject(it) }.map { Win(it.optString("app"), it.optString("title"), it.optString("id"), it.optBoolean("minimized"), it.optBoolean("guest")) }
    }.orEmpty()

    fun raise(id: String): Boolean = ask(JSONObject().put("op", "raise").put("id", id)) != null

    // ── ANY PROGRAM'S WINDOW AS A TAB (docs/SHARED_TABS.md §21, §22) ──────────────────────────────────────────────

    /** The owner name a tab holding another program's window goes by in the family's drag words (never an app's). */
    const val WINDOW = "window"

    /** One window of a program that is not the family's, as eushell describes it. [icon]: a file, or empty. */
    data class Other(val id: String, val title: String, val program: String, val entry: String, val icon: String, val guest: Boolean, val key: String = "")

    private fun other(o: JSONObject, key: String = o.optString("key")) = Other(o.optString("id"), TabWire.title(o.optString("title")), TabWire.title(o.optString("program")),
        o.optString("entry"), o.optString("icon"), o.optBoolean("guest"), key)

    /** Its answer whatever it is (null: no eushell, or not answering). */
    private fun raw(o: JSONObject, timeoutMs: Long = 1_500): JSONObject? =
        runCatching { bus.ask(NAME, PATH, NAME, "Say", o.toString(), timeoutMs)?.let { JSONObject(it) } }.getOrNull()

    /** Every ordinary window of a program that is not the family's (what "Bring in a window" lists); null: eushell can't. */
    fun others(): List<Other>? = raw(JSONObject().put("op", "others"))?.takeIf { it.optBoolean("ok") }?.optJSONArray("windows")?.let { a ->
        (0 until a.length()).map { other(a.getJSONObject(it)) }.filter { !it.guest }
    }

    /** Window [id] held from now on as a page under [key], for this program; its description, or null. */
    fun adopt(key: String, id: String): Other? = ask(JSONObject().put("op", "adopt").put("key", key).put("id", id))?.let { other(it, key) }

    /** A window let go over this program's strip ([key] said by eushell's `windrop`): taken. */
    fun claim(key: String): Other? = ask(JSONObject().put("op", "claim").put("key", key))?.let { other(it, it.optString("key", key)) }

    /** A window passed on by another family app (its tab dragged here): taken by its ticket, under a new key. */
    fun claimTicket(ticket: String): Other? = ask(JSONObject().put("op", "claim").put("ticket", ticket))?.let { other(it) }

    /** A ticket another family app may claim the window under [key] by (its tab dragged there). */
    fun pass(key: String): String? = ask(JSONObject().put("op", "pass").put("key", key))?.optString("ticket")?.takeIf { it.isNotEmpty() }

    /** The window is asked to close as its own ✕ asks. "gone" / "asked" / "unknown" (an eushell before 3) / "no" . */
    fun close(key: String): String { val a = raw(JSONObject().put("op", "close").put("key", key)); return when { a == null -> "no"; a.optBoolean("gone") -> "gone"; a.optBoolean("ok") -> "asked"; a.optString("error") == "unknown" -> "unknown"; else -> "no" } }

    /** Whether the window under [key] is still there: true, false (gone, or held elsewhere now), null (eushell not answering). */
    fun alive(key: String): Pair<Boolean, String>? {
        val a = raw(JSONObject().put("op", "adopted").put("key", key)) ?: return null
        if (!a.optBoolean("ok")) return if (a.optString("error") == "no page") false to "" else null
        return a.optBoolean("alive") to TabWire.title(a.optString("title"))
    }

    /**
     * While a window held under [key] closes: (still there, asking something: a dialog of its own is open, its "save
     * changes?"). Null: eushell not answering. "Asking" needs eushell 5 (hello version 6); before, always false.
     */
    fun closingState(key: String): Pair<Boolean, Boolean>? {
        val a = raw(JSONObject().put("op", "adopted").put("key", key)) ?: return null
        if (!a.optBoolean("ok")) return if (a.optString("error") == "no page") false to false else null
        return a.optBoolean("alive") to a.optBoolean("asking")
    }

    /**
     * CLOSING A WINDOW CLOSES WHAT IS IN IT (docs/SHARED_TABS.md §25): the page under [key] is closed on purpose; let go from
     * now on (this window gone, `drop`, this program gone), its window is not shown again while it closes (eushell 5; an
     * older one answers no and gives it back as before). [off]: taken back.
     */
    fun ending(key: String, off: Boolean = false): Boolean = say(JSONObject().put("op", "ending").put("key", key).put("off", off))

    /** Given back: its own window again where it stood before ([pointer]: where the pointer is now). */
    fun giveBack(key: String, pointer: Boolean = false) { say(JSONObject().put("op", "drop").put("key", key).put("pointer", pointer)) }

    /** This program's strip [sid] stands at [x],[y] [w]×[h] in its window [window] (null: gone), for a window dragged over it. */
    fun strip(sid: String, window: Long, x: Int, y: Int, w: Int, h: Int) { say(JSONObject().put("op", "strip").put("sid", sid).put("window", window).put("x", x).put("y", y).put("w", w).put("h", h)) }
    fun stripGone(sid: String) { say(JSONObject().put("op", "strip").put("sid", sid).put("gone", true)) }

    /** The drag words of a tab holding a window ({owner: "window", tab, ticket}); null when [text] is not such. */
    fun windowDrag(text: String?): String? = runCatching { JSONObject(text ?: "").takeIf { it.optString("owner") == WINDOW }?.optString("ticket")?.takeIf { TabWire.isKey(it) } }.getOrNull()
    fun windowDragText(ticket: String, key: String): String = JSONObject().put("v", TabWire.VERSION).put("owner", WINDOW).put("tab", "w-" + key.take(16)).put("ticket", ticket).toString()

    /**
     * What eushell says unasked (a window moved over a strip, let go there, pulled out of its tab, wanted by the dock):
     * every listener of this program hears every line. One question held open at a time, on a connection of its own.
     */
    private val heard = java.util.concurrent.CopyOnWriteArrayList<(JSONObject) -> Unit>()
    private val waiting by lazy {
        Thread({
            val line = BusLine()
            while (true) {
                val a = runCatching { line.ask(NAME, PATH, NAME, "Say", JSONObject().put("op", "wait").toString(), 25_000)?.let { JSONObject(it) } }.getOrNull()
                val events = a?.takeIf { it.optBoolean("ok") }?.optJSONArray("events")
                if (events == null) { Thread.sleep(3_000); continue }
                for (i in 0 until events.length()) { val e = events.optJSONObject(i) ?: continue; heard.forEach { runCatching { it(e) } } }
            }
        }, "eu-eushell-heard").apply { isDaemon = true; start() }
    }
    fun hear(f: (JSONObject) -> Unit) { heard += f; waiting }
    fun unhear(f: (JSONObject) -> Unit) { heard -= f }

    /** Whether eushell answered lately (looked at every few seconds off the UI thread, so a drag never waits on it). */
    @Volatile var seen = false
        private set

    init {
        Thread({ while (true) { seen = runCatching { here() }.getOrDefault(false); Thread.sleep(if (seen) 10_000 else 4_000) } }, "eu-eushell-seen").apply { isDaemon = true }.start()
    }
}
