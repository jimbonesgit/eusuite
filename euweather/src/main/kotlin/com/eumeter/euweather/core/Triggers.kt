package com.eumeter.euweather.core

import com.eumeter.common.FamilyTriggers

/**
 * EUWEATHER'S ROUTINE TRIGGERS (docs/ROUTINES.md §7, §11.1b): the notices
 * euweather already tells ([alertsDue]: rain on its way, frost tonight, a
 * weather-to-look-out-for beginning), offered to eumeter's routines. One
 * definition for the phone (FamilyOffers, through eu-seam) and the desktop
 * (its family socket, eu-desk DeskTriggers).
 *
 * NOTHING NEW IS WORKED OUT OR FETCHED FOR THIS: a firing is sent at the
 * moment a notice is told, for that notice, and only while a routine uses
 * its trigger (the family's rule: the sender asks eumeter first). What
 * crosses: the kind, for a condition its id and name, the moment and the
 * notice's title. No place, no coordinates, no forecast. eumeter never
 * touches the network: euweather judges the weather, eumeter only hears
 * that it said so.
 */
object WeatherTriggerOffers {
    const val RAIN = ALERT_RAIN
    const val FROST = ALERT_FROST
    const val CONDITION = ALERT_CONDITION
    /** The one parameter of [CONDITION]: which weather to look out for (its id). */
    const val PARAM = "condition"

    /**
     * What euweather offers; [device] = "this phone" / "this computer".
     * [conditions] in the person's own order; only those that notify can
     * fire, so only those are listed.
     */
    fun offers(device: String, conditions: List<Condition>): FamilyTriggers.Offers {
        val where = "Fires on $device when euweather notifies you of it, about your home place"
        return FamilyTriggers.Offers(
            "euweather",
            listOf(
                FamilyTriggers.Offer(RAIN, "Rain within two hours", note = "$where. Needs More › Notify me › Rain within two hours switched on in euweather."),
                FamilyTriggers.Offer(FROST, "Frost tonight", note = "$where. Needs More › Notify me › Frost tonight switched on in euweather."),
                FamilyTriggers.Offer(
                    CONDITION, "Weather you look out for begins",
                    params = listOf(FamilyTriggers.Param(PARAM, "Which", conditions.filter { it.notify }.map { FamilyTriggers.Choice(it.id, it.name.ifBlank { "Unnamed" }) }, anyLabel = "Any of them")),
                    note = "$where: a weather you look out for (More › Weather to look out for) that is set to notify you. " +
                        "A temperature level is one of those: make it in euweather.",
                ),
            ),
            note = "euweather tells eumeter only that it notified you, and of what. No place and no forecast leave euweather.",
        )
    }

    /**
     * The firing for the notice [a], told at [at]. Its id is the event's own
     * key (the rain's start, the night, the window's opening), so the same
     * notice told again, or on a second device, is the same firing.
     */
    fun fire(a: Alert, at: Long): FamilyTriggers.Fire {
        val params = if (a.kind == ALERT_CONDITION) mapOf(PARAM to a.key.substringBefore('@')) else emptyMap()
        return FamilyTriggers.Fire("euweather", a.kind, params, at, (a.kind.take(1) + ":" + a.key).take(64), a.title)
    }
}
