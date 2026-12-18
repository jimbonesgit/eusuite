package com.eumeter.eumessages.desktop

import com.eumeter.desk.EuShell
import java.io.File

/**
 * THE APPS, EACH AS ITSELF (Jim, 2026-12-18: "a simpler version … a switch in eumessages … at the top is like just
 * filter for app with notif orbs if any, and tapping goes and you just see that app its full thing itself then below …
 * a messaging app manager rather than the version where its the full messaging app replacement itself").
 *
 * With Settings › "Each app as itself" on, the window is a strip of the messaging programs messages came from, each
 * with an orb for its unread conversations, and below it the chosen program's own window, held there by eushell (the
 * family's way of holding any program's window in a family window: docs/SHARED_TABS.md §21). The first tile,
 * "Together", is eumessages as it always was. A web messenger (its notifications came from a browser) is its own page
 * in eubrowser, in a window of its own, held the same way. Nothing is closed by eumessages: leaving a tile, or closing
 * eumessages, gives the program's window back as it was.
 *
 * Where eushell is not there (another desktop, not installed), the program simply comes forward in its own window.
 *
 * The rules here are plain and tested (AppFrameTest); [AppWindows] does the holding.
 */
object AppFrame {
    /** The store's pref for the switch ("1" = on). */
    const val PREF = "frame"
    /** The order tiles were first seen in ("\n" between): a tile keeps its place, a new one comes at the end. */
    const val ORDER = "frame.order"
    /** The "Together" tile: eumessages' own inbox. */
    const val TOGETHER = ""

    data class Tile(val pkg: String, val label: String, val unread: Int)

    /**
     * The tiles, in the order each program was first seen (never A–Z, never jumping about as messages come): [order] is
     * the kept order, [sources] what messages came from. Returns the tiles and the order to keep.
     */
    fun tiles(sources: List<Source>, unread: List<String>, order: List<String>, mailAlone: Boolean, isMail: (String) -> Boolean): Pair<List<Tile>, List<String>> {
        val shown = sources.filter { it.included && it.lastTime > 0 && (mailAlone || !isMail(it.pkg)) }
        val (tiles, keep) = com.eumeter.eumessages.FrameOrder.order(shown.map { it.pkg to it.lastTime }, order)
        val counts = unread.groupingBy { it }.eachCount()
        return tiles.map { Tile(it, Sources.label(it), counts[it] ?: 0) } to keep
    }

    /** A browser's program (so the messenger is a page, and its window is found by its title). */
    fun isBrowser(exe: String): Boolean = File(exe).name.lowercase().let { n -> BROWSERS.any { it in n } } || "/eubrowser/" in exe
    private val BROWSERS = listOf("firefox", "eubrowser", "chrom", "brave", "vivaldi", "opera", "epiphany", "msedge", "librewolf", "zen")

    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")

    /**
     * [pkg]'s own window among [windows] (eushell's list of other programs' windows), or null. A program: by its launcher
     * entry or name against the program eumessages heard it from ([exe]) or its name ([label]). A web messenger: a
     * browser window whose title names it ("(2) WhatsApp — eubrowser").
     */
    fun windowFor(label: String, exe: String, windows: List<EuShell.Other>): EuShell.Other? {
        val name = norm(label)
        if (name.isEmpty()) return null
        if (exe.isNotBlank() && isBrowser(exe)) return windows.firstOrNull { norm(it.title).contains(name) }
        val bin = norm(File(exe).name.removeSuffix("-desktop").removeSuffix(".desktop"))
        fun mine(o: EuShell.Other): Boolean {
            val entry = norm(File(o.entry).name.removeSuffix(".desktop"))
            val program = norm(o.program)
            return (bin.isNotEmpty() && (entry.contains(bin) || program.contains(bin))) || entry.contains(name) || program == name || program.startsWith(name)
        }
        return windows.firstOrNull(::mine)
    }
}

/**
 * The programs' windows held under the strip, one per tile, each under a key only eumessages and eushell know. All
 * calls are slow (the session bus): never on the UI thread.
 */
class AppWindows(private val store: Store) {
    private val held = java.util.concurrent.ConcurrentHashMap<String, String>()   // pkg → eushell key

    /** What [bring] did, said under the strip when it is not simply the window. */
    sealed interface Brought {
        data class Held(val key: String) : Brought
        /** No eushell: the program was brought forward (or started) in its own window. */
        data class OwnWindow(val opened: Boolean) : Brought
        /** eushell is there but no window of it showed in time, and nothing could start it. */
        data class Nothing(val why: String) : Brought
    }

    /** [pkg]'s window held here, its own found, or started and waited for (up to [waitMs]). */
    fun bring(pkg: String, waitMs: Long = 12_000): Brought {
        held[pkg]?.let { k -> if (EuShell.alive(k)?.first == true) return Brought.Held(k) else held.remove(pkg) }
        val label = Sources.label(pkg)
        val exe = store.exeOf(pkg)
        val site = Sources.siteOf(pkg)
        val windows = EuShell.others() ?: return Brought.OwnWindow(open(pkg, exe, site))
        val found = AppFrame.windowFor(label, exe, windows) ?: run {
            if (!start(exe, site)) return Brought.Nothing("eumessages doesn't know how to start $label on this computer yet: it learns once a message from $label has arrived here.")
            val until = System.currentTimeMillis() + waitMs
            var w: EuShell.Other? = null
            while (w == null && System.currentTimeMillis() < until) { Thread.sleep(400); w = EuShell.others()?.let { AppFrame.windowFor(label, exe, it) } }
            w
        } ?: return Brought.Nothing("$label was started, but no window of it showed here.")
        val key = java.util.UUID.randomUUID().toString().replace("-", "")
        EuShell.adopt(key, found.id) ?: return Brought.OwnWindow(open(pkg, exe, site))
        held[pkg] = key
        return Brought.Held(key)
    }

    /** Every held window laid under the strip ([top] dp from the window's top) or out of sight; [shown] is the tile in view. */
    fun place(window: Long, top: Int, shown: String?, inView: Boolean) {
        for ((pkg, key) in held) EuShell.host(key, com.eumeter.desk.TabWire.Place(window, 0, top, 0, 0, inView && pkg == shown), focus = inView && pkg == shown)
    }

    /** Every window given back as it was (eumessages closing, or the switch going off). */
    fun giveBack() { for (k in held.values) EuShell.giveBack(k); held.clear() }

    private fun start(exe: String, site: String?): Boolean = when {
        exe.isNotBlank() && AppFrame.isBrowser(exe) && site != null -> Hand.launch(listOf(eubrowser() ?: exe, "--new-window", site))
        exe.isNotBlank() -> Hand.launch(Hand.command(exe))
        site != null -> eubrowser()?.let { Hand.launch(listOf(it, "--new-window", site)) } ?: false
        else -> false
    }

    private fun open(pkg: String, exe: String, site: String?): Boolean =
        (exe.isNotBlank() && !AppFrame.isBrowser(exe) && com.eumeter.desk.X11.raiseExe(exe)) || start(exe, site)

    private fun eubrowser(): String? = File(System.getProperty("user.home"), ".local/bin/eubrowser").takeIf { it.canExecute() }?.path
}
