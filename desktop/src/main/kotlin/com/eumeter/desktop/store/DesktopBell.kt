package com.eumeter.desktop.store

import com.eumeter.common.BellBook
import com.eumeter.common.DeskBell
import com.eumeter.common.EuApps
import com.eumeter.common.NotifBell
import com.eumeter.common.SafeFile
import com.eumeter.desk.FamilySocket
import com.eumeter.ui.bell.BellItem
import com.eumeter.ui.bell.BellState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * THE BELL ON THIS COMPUTER (docs/DESKTOP_PARITY.md #2) — the phone's
 * TrayBellModel with the desktop's listener. One owner per part, as on the
 * phone:
 *  - EVERY SWITCH is here (Settings › Notifications: "The bell keeps",
 *    "Emails count as messages", "Notifications only in the bell"), kept on
 *    this computer, never synced, told to the listener on every change AND on
 *    every read, so it acts on them while eumeter is closed. A room's "only in
 *    the bell" reaches it through context.json (FamilyDoor.setContext) — no
 *    second switch.
 *  - THE LISTENING is eumessages desktop's (it watches the session's
 *    notification bus; eu-common [DeskBell]).
 *  - eumeter reads the bell as a WINDOW: shown, kept nowhere in eumeter.
 */
object DesktopBell {
    private val file get() = File(Prefs.dir, "bell.json")

    private fun load(): JSONObject = runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())
    private fun save(o: JSONObject) { runCatching { SafeFile.writeText(file, o.toString(), ownerOnly = true) } }

    private val _settings = MutableStateFlow(NotifBell.Settings.parse(load().optString("settings")))
    val settings: StateFlow<NotifBell.Settings> get() = _settings

    /** When the bell was last opened here: the count is what came after. */
    fun seenAt(): Long = load().optLong("seenAt", 0L)
    fun markSeen() { save(load().put("seenAt", System.currentTimeMillis())) }

    /** Saved here and told to the listener at once (off the UI thread). */
    fun setSettings(s: NotifBell.Settings) {
        save(load().put("settings", s.format()))
        _settings.value = s
        Thread({ push() }, "eumeter-bell").apply { isDaemon = true }.start()
    }

    /** Blocking: tells eumessages the switches. False when it isn't running. */
    fun push(): Boolean = FamilySocket.ask(EuApps.EUMESSAGES,
        JSONObject().put("op", DeskBell.OP_SETTINGS).put(DeskBell.KEY_SETTINGS, _settings.value.format()))?.optBoolean("ok") == true

    /** Why the bell can't hear. */
    enum class Problem { NO_EUMESSAGES, NOT_RUNNING, NOT_LISTENING }

    private fun installed(): Boolean = EuApps.EUMESSAGES.desktopProgram?.let { p ->
        listOf(File("/opt/$p/bin/$p"), File(System.getProperty("user.home"), ".local/bin/$p")).any { it.canExecute() }
    } ?: false

    fun problemText(p: Problem, trouble: String = ""): String = when (p) {
        Problem.NO_EUMESSAGES -> "The bell needs eumessages, the family program that hears this computer's notifications. It isn't installed."
        Problem.NOT_RUNNING -> "eumessages isn't running, so nothing reaches the bell. Click to start it."
        Problem.NOT_LISTENING -> "eumessages isn't hearing notifications right now" + (if (trouble.isNotBlank()) ": $trouble" else ".") + " Click to open it."
    }

    fun fixLabel(p: Problem): String? = when (p) {
        Problem.NO_EUMESSAGES -> null
        Problem.NOT_RUNNING -> "Start eumessages"
        Problem.NOT_LISTENING -> "Open eumessages"
    }

    /** The way to fix [p]: start eumessages quietly, or bring it forward. */
    fun fix(p: Problem) {
        when (p) {
            Problem.NO_EUMESSAGES -> Unit
            Problem.NOT_LISTENING -> FamilySocket.ask(EuApps.EUMESSAGES, JSONObject().put("op", "show"))
            Problem.NOT_RUNNING -> EuApps.EUMESSAGES.desktopProgram?.let { p2 ->
                listOf(File("/opt/$p2/bin/$p2"), File(System.getProperty("user.home"), ".local/bin/$p2")).firstOrNull { it.canExecute() }
            }?.let { bin ->
                runCatching {
                    ProcessBuilder(bin.absolutePath, "--hidden").redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD).start()
                }
            }
        }
    }

    /** The bell as last read, with the problem it last had (for the fix). */
    data class Read(val state: BellState, val problem: Problem?)

    /** Blocking: the bell now — read from eumessages, the switches told on the way. Never throws. [roomAsks] = a room's rule in force here. */
    fun read(roomAsks: Boolean): Read {
        val s = _settings.value
        fun absent(p: Problem) = Read(BellState(s, NotifBell.onlyInBell(s, roomAsks), 0L, "", emptyList(), problemText(p), fixLabel(p)), p)
        val reply = runCatching {
            FamilySocket.ask(EuApps.EUMESSAGES, JSONObject().put("op", DeskBell.OP_BELL).put(DeskBell.KEY_SETTINGS, s.format()))
        }.getOrNull()?.takeIf { it.optBoolean("ok") }
            ?: return absent(if (installed()) Problem.NOT_RUNNING else Problem.NO_EUMESSAGES)
        val o = runCatching { JSONObject(reply.optString(DeskBell.KEY_JSON)) }.getOrDefault(JSONObject())
        val items = runCatching {
            val a = o.optJSONArray("items") ?: JSONArray()
            List(a.length()) { i -> BellBook.Item.of(a.getJSONObject(i)) }.map { BellItem(it.id, it.pkg, it.app.ifBlank { it.pkg }, it.title, it.text, it.at) }
        }.getOrDefault(emptyList())
        val problem = if (!o.optBoolean("listening", true)) Problem.NOT_LISTENING else null
        return Read(
            BellState(s, o.optBoolean("onlyInBell"), o.optLong("since"), o.optString("room"), items,
                problem?.let { problemText(it, o.optString("trouble")) }, problem?.let(::fixLabel)),
            problem,
        )
    }

    /** Hands one to eumessages, which opens it where it came from (the conversation, or its program). */
    fun open(id: Long) { FamilySocket.ask(EuApps.EUMESSAGES, JSONObject().put("op", DeskBell.OP_OPEN).put("id", id)) }

    fun clear() { FamilySocket.ask(EuApps.EUMESSAGES, JSONObject().put("op", DeskBell.OP_CLEAR)) }
}
