package com.eumeter.euclock.desktop

import com.eumeter.common.FamilySwitches

/**
 * EUTIME'S SWITCH FOR EUMETER'S "WHAT IS RECORDED" on the desktop (docs/TRACKED.md §4):
 * `use` = Data › "Let eumeter record these", read and written exactly as the Data page
 * does ([DeskPrefs.shareWithEumeter]). Over the family socket, the person's own (0600).
 */
object DeskSwitchOffers {
    fun offers(get: () -> Boolean = { DeskPrefs().shareWithEumeter }, set: (Boolean) -> Unit = { DeskPrefs().shareWithEumeter = it }): List<FamilySwitches.Offer> =
        listOf(FamilySwitches.Offer("use", get, set))
}
