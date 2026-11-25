package com.eumeter.eusync.desktop

import com.eumeter.common.FamilySwitches

/**
 * EUSYNC'S SWITCH FOR EUMETER'S "WHAT IS RECORDED" on the desktop (docs/TRACKED.md §4):
 * `runs` = "Runs on its own" (on = not paused), the very value that switch keeps
 * ([DeskPrefs.paused]; the watcher and the timer read it each time). Carrying itself is
 * set up in eusync (an account, a folder) and never turned from elsewhere.
 */
object DeskSwitchOffers {
    const val RUNS = "runs"

    fun offers(get: () -> Boolean = { !DeskPrefs.paused }, set: (Boolean) -> Unit = { on -> DeskPrefs.paused = !on }): List<FamilySwitches.Offer> =
        listOf(FamilySwitches.Offer(RUNS, get, set))
}
