package com.eumeter.eumessages.desktop

import com.eumeter.desk.EuShell
import java.io.File

/**
 * A PROGRAM AS ITSELF, from its own place ("Open WhatsApp"): its own window, found among the desktop's and held beside the
 * list by eushell (the family's way of holding any program's window in a family window: docs/SHARED_TABS.md §21). A web
 * messenger (its notifications came from a browser) is its own page in eubrowser, in a window of its own, held the same
 * way. Nothing is closed by eumessages: leaving it, or closing eumessages, gives the window back as it was. Where eushell
 * is not there the program simply comes forward in its own window. (Until 2026-12-20 a strip over the inbox did this.)
 *
 * The rules here are plain and tested (AppFrameTest); [AppWindows] does the holding.
 */
object AppFrame {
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
 * A CONVERSATION OPENED IN ITS OWN PROGRAM IS HELD HERE TOO (Jim, 2026-12-22: "desktop can hold windows of other
 * apps just like how mobile can in app specific views"): "Open in WhatsApp" from a conversation, or a message
 * handed to its program, shows that program's window beside the list, in the program's own place, and Back
 * returns to the conversation. The same holding as "Open WhatsApp" above (eushell), nothing new.
 *
 * WHEN IT HOLDS: the switch is on (Settings › Reading and sending; on unless switched off) AND eushell answers
 * on this session. WHEN IT LETS GO: Back or Esc, another pane, the window closing, eumessages quitting: the
 * window is given back as it was, never closed. WITHOUT eushell (another desktop, the extension off) the
 * program comes forward in its own window as before, and that is said once, in the window.
 */
object ProgramHold {
    const val TITLE = "Programs open inside eumessages"
    const val ABOUT = "A conversation opened in its own program shows that program's window here, beside the list, and gives it back as it was when you go back. " +
        "This takes eushell, the family's GNOME extension. Without it, or with this off, the program comes forward in its own window."

    /** Does opening a conversation in its program hold the window here? [eushell] is asked only when the switch is on. */
    fun holds(switchOn: Boolean, eushell: () -> Boolean): Boolean = switchOn && eushell()

    /** Said once, in the window, when it was asked for and cannot be done on this session. */
    fun cannot(program: String) = "$program is in its own window: holding it inside eumessages takes eushell, the family's GNOME extension, which did not answer here."
}

/** What holding a window asks of the desktop (eushell). A stand-in answers in tests; nothing there ever asks the real session. */
interface WindowShell {
    fun others(): List<EuShell.Other>?
    fun adopt(key: String, id: String): EuShell.Other?
    fun alive(key: String): Boolean
    fun host(key: String, at: com.eumeter.desk.TabWire.Place, focus: Boolean)
    fun giveBack(key: String)

    object Real : WindowShell {
        override fun others() = EuShell.others()
        override fun adopt(key: String, id: String) = EuShell.adopt(key, id)
        override fun alive(key: String) = EuShell.alive(key)?.first == true
        override fun host(key: String, at: com.eumeter.desk.TabWire.Place, focus: Boolean) { EuShell.host(key, at, focus) }
        override fun giveBack(key: String) = EuShell.giveBack(key)
    }
}

/**
 * The programs' windows held in eumessages' own, each under a key only eumessages and eushell know. All
 * calls are slow (the session bus): never on the UI thread.
 */
class AppWindows(
    private val store: Store, private val shell: WindowShell = WindowShell.Real,
    /** A program's window brought forward by its executable, and a program started (the family's plumbing; stand-ins in tests). */
    private val raise: (String) -> Boolean = { com.eumeter.desk.X11.raiseExe(it) }, private val launch: (List<String>) -> Boolean = Hand::launch,
) {
    private val held = java.util.concurrent.ConcurrentHashMap<String, String>()   // pkg → eushell key
    @Volatile private var left = false

    /** What [bring] did, said there when it is not simply the window. */
    sealed interface Brought {
        data class Held(val key: String) : Brought
        /** No eushell: the program was brought forward (or started) in its own window. */
        data class OwnWindow(val opened: Boolean) : Brought
        /** eushell is there but no window of it showed in time, and nothing could start it. */
        data class Nothing(val why: String) : Brought
    }

    /** [pkg]'s window held here, its own found, or started and waited for (up to [waitMs]). */
    fun bring(pkg: String, waitMs: Long = 12_000): Brought {
        held[pkg]?.let { k -> if (shell.alive(k)) return Brought.Held(k) else held.remove(pkg) }
        val label = Sources.label(pkg)
        val exe = store.exeOf(pkg)
        val site = Sources.siteOf(pkg)
        val windows = shell.others() ?: return Brought.OwnWindow(open(pkg, exe, site))
        val found = AppFrame.windowFor(label, exe, windows) ?: run {
            if (!start(exe, site)) return Brought.Nothing("eumessages doesn't know how to start $label on this computer yet: it learns once a message from $label has arrived here.")
            val until = System.currentTimeMillis() + waitMs
            var w: EuShell.Other? = null
            while (w == null && System.currentTimeMillis() < until) { Thread.sleep(400); w = shell.others()?.let { AppFrame.windowFor(label, exe, it) } }
            w
        } ?: return Brought.Nothing("$label was started, but no window of it showed here.")
        val key = java.util.UUID.randomUUID().toString().replace("-", "")
        shell.adopt(key, found.id) ?: return Brought.OwnWindow(open(pkg, exe, site))
        held[pkg] = key
        if (left) { giveBack(); return Brought.Nothing("") }
        return Brought.Held(key)
    }

    /** [shown]'s window laid from ([left], [top]) dp to the window's far corner, every other held one out of sight. */
    fun place(window: Long, left: Int, top: Int, shown: String, inView: Boolean) {
        for ((pkg, key) in held) shell.host(key, com.eumeter.desk.TabWire.Place(window, left, top, 0, 0, inView && pkg == shown), focus = inView && pkg == shown)
    }

    /** Every window given back as it was (left, or eumessages closing); one still being brought is given back as soon as it comes. */
    fun giveBack() { left = true; for (k in held.values) shell.giveBack(k); held.clear() }

    private fun start(exe: String, site: String?): Boolean = when {
        exe.isNotBlank() && AppFrame.isBrowser(exe) && site != null -> launch(listOf(eubrowser() ?: exe, "--new-window", site))
        exe.isNotBlank() -> launch(Hand.command(exe))
        site != null -> eubrowser()?.let { launch(listOf(it, "--new-window", site)) } ?: false
        else -> false
    }

    private fun open(pkg: String, exe: String, site: String?): Boolean =
        (exe.isNotBlank() && !AppFrame.isBrowser(exe) && raise(exe)) || start(exe, site)

    private fun eubrowser(): String? = File(System.getProperty("user.home"), ".local/bin/eubrowser").takeIf { it.canExecute() }?.path
}
