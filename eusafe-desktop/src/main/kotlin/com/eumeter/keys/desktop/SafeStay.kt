package com.eumeter.keys.desktop

import com.eumeter.desk.FamilyTray

/**
 * WITH ITS WINDOW CLOSED EUSAFE IS IN THE TRAY, OR IT IS NOT RUNNING
 * (docs/FAMILY_UI.md §22; docs/EUSAFE.md §14.34).
 *
 * Until 2026-12-23, with eubrowser's filling, the SSH agent or the terminal
 * command switched on, closing eusafe's window put it away and the program
 * went on with nothing on screen, and a start at login for the SSH agent
 * never showed anything at all: a password manager running where its owner
 * could not see it or end it. Jim, the same day, of eumessages doing the
 * same: "never have any apps silently stay open when users try to close."
 *
 * Now those three switches are also what puts eusafe's icon (its own mark)
 * in the tray, with Open and Quit in its menu (eu-desk StayTray). Closing
 * the window leaves eusafe there only while the icon really is in the tray;
 * otherwise closing quits, and eubrowser starts eusafe again when a login
 * box needs it. Started at login on a desktop with no tray, its window
 * comes up (locked) instead of nothing.
 */
internal object SafeStay {
    /** What closing the window does: true = into the tray, false = eusafe quits. */
    fun closeHides(staysOn: Boolean, tray: FamilyTray.State?): Boolean = staysOn && tray == FamilyTray.State.UP

    /** Settings › This computer: what closing the window does here, in one state with the icon. Null: nothing to say. */
    fun words(staysOn: Boolean, tray: FamilyTray.State?): String? = when {
        !staysOn -> "Closing the window quits eusafe."
        tray == FamilyTray.State.UP -> "With its window closed, eusafe stays in the tray for what you switched on (eubrowser's filling, the SSH agent, the terminal command). Open and Quit are in its icon's menu."
        tray == FamilyTray.State.NO_TRAY -> "No tray on this desktop: nothing here shows indicator icons (on GNOME, the AppIndicator extension draws them), so closing the window quits eusafe. eubrowser starts it again when a login box needs it."
        else -> null
    }
}
