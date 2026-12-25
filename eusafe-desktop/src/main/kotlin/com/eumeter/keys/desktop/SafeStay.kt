package com.eumeter.keys.desktop

import com.eumeter.desk.FamilyTray
import java.io.File

/**
 * WITH ITS WINDOW CLOSED EUSAFE IS IN THE TRAY, OR IT IS NOT RUNNING
 * (docs/FAMILY_UI.md §22; docs/EUSAFE.md §14.34, §14.35).
 *
 * Until 2026-12-23, with eubrowser's filling, the SSH agent or the terminal
 * command switched on, closing eusafe's window put it away and the program
 * went on with nothing on screen, and a start at login for the SSH agent
 * never showed anything at all: a password manager running where its owner
 * could not see it or end it. Jim, the same day, of eumessages doing the
 * same: "never have any apps silently stay open when users try to close."
 *
 * That day's first answer put the icon in the tray only while one of those
 * three switches was on. Jim, later the same day: eusafe "should have a
 * general locked/unlocked icon and option to unlock … a general lock or not
 * with quick option to lock or unlock as the user desires", and, asked
 * whether the icon should then show whenever eusafe runs: "yes build it that
 * way, icon always showing."
 *
 * So: eusafe's icon is in the tray for as long as eusafe runs, and shows
 * whether the vault is locked (SafeTray). Closing the window leaves eusafe
 * there, in the state it is in, only while the icon really is in the tray;
 * otherwise closing quits, and eubrowser starts eusafe again when a login
 * box needs it. Started at login on a desktop with no tray, its window comes
 * up (locked) instead of nothing. Quit is in the icon's menu.
 */
internal object SafeStay {
    /** What closing the window does: true = into the tray, false = eusafe quits. */
    fun closeHides(tray: FamilyTray.State?): Boolean = tray == FamilyTray.State.UP

    /** A page that holds the 24 words: it does not wait behind a closed window (the offer of an easier way in, a set-up's first step). */
    fun leavesWords(screen: com.eumeter.keys.ui.LockModel.Screen): Boolean =
        screen is com.eumeter.keys.ui.LockModel.Screen.Quick || screen is com.eumeter.keys.ui.LockModel.Screen.Start

    /**
     * THE WINDOW IS PUT AWAY and eusafe goes on in the tray (closed by the person, or gone again after an unlock another
     * program asked for). One place for what that means, whatever page is up and whether the vault is open or locked
     * (2026-12-24): a page that holds the 24 words of a set-up is ended as on the phone ([leavesWords]); every page is
     * left, so that words on show, a proof just given and anything typed and not sent do not wait for whoever opens the
     * window next ([com.eumeter.keys.ui.LockModel.leavePages]); and the vault locks where the person's switch says so.
     */
    fun putAway(model: com.eumeter.keys.ui.LockModel, lockOnClose: Boolean, why: String = "Locked when you closed its window.", proofStays: Boolean = false) {
        if (leavesWords(model.screen)) model.windowGone()
        model.leavePages(proofStays)
        if (lockOnClose) model.lock(why)
    }

    /**
     * The tray icon went and the window comes back unasked: locked FIRST, so that an open vault is not put on the
     * screen by the tray's going. (Every other way the window comes up without the person's hand on eusafe locks
     * first too, where it was not showing: [askedFor].)
     */
    fun cameBack(model: com.eumeter.keys.ui.LockModel) { model.leavePages(); model.lock("Locked: eusafe's tray icon went away, so its window came back.") }

    /**
     * EUSAFE'S WINDOW IS ASKED FOR FROM OUTSIDE EUSAFE (2026-12-24): another start of eusafe (the launcher, the dock),
     * a browser's "Open eusafe", a family link to an entry, the family socket's "show". None of these is the person's
     * hand on eusafe itself, and any program of the account can send each of them: with eusafe unlocked in the tray,
     * that put the open vault, or a named entry, on the screen at a moment of a program's choosing (while the screen
     * is shared, say). So where the window is NOT SHOWING (put away, or down in the bar) and the vault is open, eusafe
     * LOCKS FIRST, and what comes up is the locked page; a link's entry is shown after the unlock. A window that is
     * already showing only comes forward, as it is. The tray's own Open eusafe, and its Unlock, are the person's and
     * are not this: they open what is there. (eubrowser's "open in eusafe" is asked from outside like the rest: the
     * person unlocks once more, with the PIN or the fingerprint where one is set.)
     *
     * ONE RULE FOR EVERY REQUEST FROM OUTSIDE (2026-12-25, the fifth read). Two ways round the above were left: the
     * tray's menu pressed over the session bus by a program that is not the tray, and the family socket's "find"
     * (quick find over the open vault, Enter copying the first password). Both come through here now. The whole list
     * of what can be asked of a running eusafe from outside its windows, and what each may do:
     *  - show, open (a link), a second start, a browser's "Open eusafe", the tray's Open pressed by another program,
     *    find: the window or the small window, LOCKED FIRST where eusafe was not showing;
     *  - toggle-lock, the tray's Lock now and Unlock: lock, or ask for the passphrase in eusafe's own box; nothing shown;
     *  - quit (the family socket's, the tray's Quit pressed by another program): eusafe ends, which locks, and the
     *    next start SAYS it was ended from outside ([EndedOutside]);
     *  - a backup's switch (eumeter's "What is recorded"): turned, and SAID in eusafe's window ([switched]).
     */
    fun askedFor(model: com.eumeter.keys.ui.LockModel, showing: Boolean) {
        if (showing || !(model.keyHeld || model.openState() != null)) return
        model.leavePages()
        model.lock(ASKED_FOR)
    }
    /**
     * What a backup's switch turned over the family socket says in eusafe; null: nothing changed. [before], [after]:
     * every switch by its id. (Any program of the account can send it; eumeter's page is the one that should.)
     */
    fun switched(before: Map<String, Boolean>, after: Map<String, Boolean>): String? {
        val changed = after.filter { (k, v) -> before[k] != v }
        if (changed.isEmpty()) return null
        fun name(k: String) = if (k == com.eumeter.keys.ui.ProtectSwitches.CARRY) "carrying the backups with eusync" else "the backup of $k"
        val off = changed.filterValues { !it }.keys.map(::name); val on = changed.filterValues { it }.keys.map(::name)
        return "Changed from outside eusafe's window (eumeter's \u201cWhat is recorded\u201d page does this, and so can any program of this account): " +
            listOfNotNull(off.takeIf { it.isNotEmpty() }?.let { "switched OFF: " + it.joinToString(", ") }, on.takeIf { it.isNotEmpty() }?.let { "switched on: " + it.joinToString(", ") }).joinToString("; ") +
            ". Settings \u203a Protect shows how they stand and turns them back."
    }

    /**
     * EUSAFE WAS ENDED FROM OUTSIDE ITS OWN WINDOWS AND TRAY: one small file says how, and the next start says it
     * once. Ending eusafe cannot be kept from a program of the same account (it can end the process), and ends
     * nothing worse than the SSH agent, the filling and the terminal command until eusafe is started again; but it
     * used to happen without a word.
     */
    class EndedOutside(private val dir: File, private val clock: () -> Long = System::currentTimeMillis) {
        private val file get() = File(dir, "ended-outside")
        fun note(how: String) { runCatching { dir.mkdirs(); com.eumeter.common.SafeFile.writeText(file, "${clock()}|$how\n", ownerOnly = true) } }
        /** What to say now, once; null: the last end was the person's own. */
        fun said(): String? {
            val t = runCatching { file.takeIf { it.isFile }?.readText()?.trim() }.getOrNull() ?: return null
            runCatching { file.delete() }
            val at = t.substringBefore('|').toLongOrNull() ?: return null
            val how = com.eumeter.keys.core.Shown.name(t.substringAfter('|', ""), 120).ifEmpty { return null }
            return "eusafe was ended on ${com.eumeter.common.EuDate.date(at)} at ${java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalTime().withNano(0).toString().take(5)} " +
                "from outside its own window: by $how. Until this start, nothing could ask it for a login, a key or a secret."
        }
    }

    const val ASKED_FOR = "Locked: eusafe's window was asked for from outside eusafe while it was put away. Opened from its tray icon, it comes up as you left it."

    /** Settings › This computer: what closing the window does here, in one state with the icon. Null: nothing to say yet. */
    fun words(tray: FamilyTray.State?): String? = when (tray) {
        FamilyTray.State.UP -> "With its window closed, eusafe stays in the tray and still locks by itself. The switch above says whether closing locks it at once. Its icon shows whether it is locked; Unlock, Lock now, Open and Quit are in the icon's menu."
        FamilyTray.State.NO_TRAY -> "No tray on this desktop: nothing here shows indicator icons (on GNOME, the AppIndicator extension draws them), so closing the window quits eusafe. eubrowser starts it again when a login box needs it."
        else -> null
    }
}

/**
 * SAID ONCE, TO SOMEONE WHO HAD EUSAFE BEFORE: closing its window used to
 * quit it (or, with a switch on, to leave it running unseen). Kept in the
 * window until they put it away; never said to someone new, whose first
 * eusafe is this one. One small file beside this computer's record:
 * "due" (still to be said), "said", or "new" (nobody to tell).
 */
internal class TrayTold(private val dir: File) {
    private val file get() = File(dir, "tray-told")
    private fun read(): String = runCatching { file.takeIf { it.isFile }?.readText()?.trim() }.getOrNull().orEmpty()
    private fun write(v: String) { runCatching { dir.mkdirs(); com.eumeter.common.SafeFile.writeText(file, v + "\n", ownerOnly = true) } }

    /** Looked at once as eusafe starts, before it writes anything of its own: had this person an eusafe here already? */
    fun atStart() {
        if (read().isNotEmpty()) return
        val before = listOf("device.json", "device.json.bak", "bridge.json").any { File(dir, it).isFile }
        write(if (before) "due" else "new")
    }

    val due: Boolean get() = read() == "due"
    fun said() = write("said")

    companion object {
        /** What changed, for the tray as it is now; null: nothing to say here yet (the tray has not answered). [stayed]: one of the three switches was on, so it used to go on unseen. */
        fun words(tray: FamilyTray.State?, stayed: Boolean): String? = when {
            tray == FamilyTray.State.UP -> "Changed: eusafe now stays in the tray when you close its window. Its icon shows whether it is locked. To end it, choose Quit eusafe in the icon's menu."
            tray == FamilyTray.State.NO_TRAY && stayed -> "Changed: eusafe no longer stays open unseen. This desktop shows no tray icon, so closing the window now quits eusafe."
            else -> null
        }
    }
}
