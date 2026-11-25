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

    /** Either: over; the page's window is an ordinary one again. */
    fun drop(key: String) { say(JSONObject().put("op", "drop").put("key", key)) }
}
