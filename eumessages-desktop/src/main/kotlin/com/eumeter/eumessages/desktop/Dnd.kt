package com.eumeter.eumessages.desktop

import com.eumeter.common.SafeFile
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * A DESKTOP'S DO-NOT-DISTURB, as far as eumessages can reach it: whether
 * banners show. null from [banners] = this desktop offers nothing we know
 * how to switch, and nothing is changed.
 */
interface DeskDnd {
    /** Banners show now? null = unknown / unsupported. */
    fun banners(): Boolean?
    /** Sets it; false when it didn't take. */
    fun setBanners(on: Boolean): Boolean

    companion object {
        /** The one this desktop has: GNOME's (also Ubuntu's, which says "ubuntu:GNOME"); none elsewhere. */
        fun detect(env: Map<String, String> = System.getenv()): DeskDnd? {
            val desk = (env["XDG_CURRENT_DESKTOP"].orEmpty() + ":" + env["XDG_SESSION_DESKTOP"].orEmpty()).uppercase()
            if ("GNOME" !in desk) return null
            return GnomeDnd().takeIf { it.banners() != null }
        }
    }
}

/** GNOME: `org.gnome.desktop.notifications show-banners` (the shell's own Do Not Disturb switch), through gsettings. */
class GnomeDnd(private val run: (List<String>) -> String? = ::gsettings) : DeskDnd {
    override fun banners(): Boolean? = when (run(listOf("get", SCHEMA, KEY))?.trim()) { "true" -> true; "false" -> false; else -> null }
    override fun setBanners(on: Boolean): Boolean = run(listOf("set", SCHEMA, KEY, on.toString())) != null && banners() == on

    companion object {
        const val SCHEMA = "org.gnome.desktop.notifications"
        const val KEY = "show-banners"

        /** gsettings' answer, or null when it failed. */
        private fun gsettings(args: List<String>): String? = runCatching {
            val p = ProcessBuilder(listOf("gsettings") + args).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            if (!p.waitFor(5, TimeUnit.SECONDS) || p.exitValue() != 0) null else out
        }.getOrNull()
    }
}

/**
 * ONLY IN THE BELL KEEPS THE DESKTOP QUIET (the phone's euhome turns on
 * priority mode the same way, Bell.quiet): while it holds, the desktop's
 * do-not-disturb is on, so a notification taken down never flashes first.
 *
 * Put back only if WE turned it on and the person hasn't changed it since;
 * if it was already on, it was never ours. What it was is written down
 * BEFORE it is changed ([file]), so a crash can't leave it changed: the next
 * start ([recover]) puts it back, and a normal exit does so too.
 * [marker] (DeskBell.DND_HELD_FILE in the family's runtime folder) tells the
 * family's programs it is held, so what must show is posted critical.
 */
class DndHold(private val file: File, private val dnd: DeskDnd?, private val marker: File?) {
    private val lock = Any()

    /** Held by us right now. */
    fun held(): Boolean = synchronized(lock) { file.exists() }

    /** At start: a do-not-disturb a run before left on (a crash) is put back. */
    fun recover() { release() }

    /** Holds while [want], lets go otherwise. Idempotent. */
    fun hold(want: Boolean) { if (want) take() else release() }

    private fun take() { synchronized(lock) {
        if (file.exists() || dnd == null) return
        val cur = dnd.banners() ?: return
        if (!cur) return                                          // already quiet: the person's, not ours
        // written first: whatever happens next, the next start knows what to put back
        SafeFile.writeText(file, JSONObject().put("banners", true).put("at", System.currentTimeMillis()).toString(), ownerOnly = true)
        if (dnd.setBanners(false)) runCatching { marker?.let { SafeFile.writeText(it, "1", ownerOnly = true) } }
        else file.delete()
    } }

    private fun release() { synchronized(lock) {
        if (!file.exists()) { marker?.delete(); return }
        if (dnd == null) { marker?.delete(); return }              // can't be reached now (another desktop): kept to put back when it can
        val prior = runCatching { JSONObject(file.readText()).optBoolean("banners", true) }.getOrDefault(true)
        // only if it is still as we left it: the person may have changed it meanwhile
        if (dnd.banners() == false && prior) dnd.setBanners(true)
        file.delete()
        marker?.delete()
    } }
}
