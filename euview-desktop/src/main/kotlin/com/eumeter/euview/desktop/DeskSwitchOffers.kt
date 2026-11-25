package com.eumeter.euview.desktop

import com.eumeter.common.FamilySwitches

/**
 * EUVIEW'S SWITCH FOR EUMETER'S "WHAT IS RECORDED" on the desktop (docs/TRACKED.md §4):
 * `keep_recents` = the start screen's "Remember the files I open", through
 * [Session.changeKeepRecents] (off forgets the list and the places files were left at, as there),
 * turned on the window's own thread. Over the family socket, the person's own (0600).
 */
object DeskSwitchOffers {
    fun offers(
        get: () -> Boolean = { Session.keepRecents },
        set: (Boolean) -> Unit = { on -> onUiAndWait { Session.changeKeepRecents(on) } },
    ): List<FamilySwitches.Offer> = listOf(FamilySwitches.Offer("keep_recents", get, set))

    private fun onUiAndWait(run: () -> Unit) {
        if (java.awt.EventQueue.isDispatchThread()) run() else java.awt.EventQueue.invokeAndWait { runCatching(run) }
    }
}
