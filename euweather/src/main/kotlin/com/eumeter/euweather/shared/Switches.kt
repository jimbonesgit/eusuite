package com.eumeter.euweather

import com.eumeter.common.FamilySwitches

/**
 * EUWEATHER'S SWITCHES FOR EUMETER'S "WHAT IS RECORDED" (docs/TRACKED.md §4),
 * phone and desktop alike: each one the store's own getter and the very
 * setter euweather's Settings calls, so turning it from eumeter is turning
 * it here. Answered only to eumeter (the phone's door checks the caller; the
 * desktop's socket is the person's own).
 *
 * [phone]: "Rough place while euweather is closed" (`history_follow`) and
 * "here follows the phone" exist on the phone only.
 */
object WeatherSwitches {
    fun offers(store: Store, phone: Boolean): List<FamilySwitches.Offer> = buildList {
        if (phone) {
            add(FamilySwitches.Offer("here_follows", { store.hereFollows }, store::useHereFollows))
            add(FamilySwitches.Offer("history_follow", { store.historyFollows }, store::useHistoryFollows))
        }
        add(FamilySwitches.Offer("history_keep", { store.keepingHistory }, store::useKeepingHistory))
        add(FamilySwitches.Offer("history_offer", { store.offeringHistory }, store::useOfferingHistory))
        add(FamilySwitches.Offer("carry", { store.carrying }, store::useCarrying))
    }
}
