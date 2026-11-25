package com.eumeter.eumaps

import android.content.Context
import com.eumeter.common.FamilySwitches

/**
 * EUMAPS' SWITCHES FOR EUMETER'S "WHAT IS RECORDED" (docs/TRACKED.md §4),
 * each wired to what its own Settings switch does:
 *  - `location_record` — "Record where I go": [LocationRecorder.setWanted], which starts or stops
 *    the recorder at once. Turned on from eumeter it records as soon as Android allows the location
 *    "all the time"; until then eumaps' Settings says what is missing (eumeter can't grant it).
 *  - `routine_places` — "Saved places for eumeter's routines": kept by the page (web/src/family.js),
 *    so it is turned here and taken by the page when it next opens ([PlaceTriggers.setFromFamily]).
 */
object MapsSwitches {
    fun offers(ctx: Context): List<FamilySwitches.Offer> = listOf(
        FamilySwitches.Offer("location_record", { LocationRecorder.wanted(ctx) }, { on -> LocationRecorder.setWanted(ctx, on) }),
        FamilySwitches.Offer("routine_places", { PlaceTriggers.on(ctx) }, { on -> PlaceTriggers.setFromFamily(ctx, on) }),
    )
}
