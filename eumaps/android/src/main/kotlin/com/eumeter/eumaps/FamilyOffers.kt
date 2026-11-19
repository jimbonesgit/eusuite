package com.eumeter.eumaps

import android.content.Context
import android.os.Bundle
import com.eumeter.common.FamilyTriggers
import com.eumeter.common.PlaceWatch
import com.eumeter.seam.EuOffers
import com.eumeter.seam.EuTriggers
import org.json.JSONArray

/**
 * WHAT EUMAPS OFFERS THE FAMILY on the phone (eu-seam):
 *  - `triggers` — "Arrive at a place" and "Leave a place" for eumeter's
 *    routines (docs/ROUTINES.md R2; Jim, 2026-11-19: "eumaps can have
 *    place based routines"). Answered to eumeter alone ([EuTriggers.answerOffer]).
 *    The places are the person's saved places — only their ids and names
 *    are told, and only while Settings › "Saved places for eumeter's
 *    routines" is on ([PlaceTriggers.on]). Off, eumaps still lists the two
 *    triggers, with no places and a line saying where to turn it on.
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> = listOf(FamilyTriggers.OP_OFFER)
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? = when (method) {
        FamilyTriggers.OP_OFFER -> EuTriggers.answerOffer(PlaceTriggers.offers(ctx), caller)
        else -> null
    }
}

/**
 * ARRIVING AND LEAVING, as eumaps notices it. eumaps asks for no location of
 * its own and has no background location: the fixes are the ones the map
 * already receives while it follows the person (after a tap of ◎, while the
 * app is in front). So a trigger fires only while that runs — the editor in
 * eumeter says so. The saved places and the switch are handed over by the
 * page (MainActivity's bridge: `familyPlaces`); the coordinates stay here.
 */
object PlaceTriggers {
    const val ARRIVE = "arrive"
    const val LEAVE = "leave"
    private const val PREFS = "family_places"
    private const val KEY_ON = "on"
    private const val KEY_PLACES = "places"
    private const val KEY_STATE = "state"

    private val watch = PlaceWatch()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun on(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ON, false)

    /** The saved places as the page keeps them ([{key, name, lat, lon}]). */
    fun places(ctx: Context): List<PlaceWatch.Place> = runCatching {
        val a = JSONArray(prefs(ctx).getString(KEY_PLACES, "[]"))
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val key = o.optString("key").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (!o.has("lat") || !o.has("lon")) return@mapNotNull null
            PlaceWatch.Place(key, o.optString("name").ifBlank { "Place" }, o.optDouble("lat"), o.optDouble("lon"))
        }
    }.getOrDefault(emptyList())

    /** From the page: the saved places and the switch. Turning it off forgets where the person was. */
    fun handOver(ctx: Context, placesJson: String, on: Boolean) {
        val e = prefs(ctx).edit().putString(KEY_PLACES, placesJson).putBoolean(KEY_ON, on)
        if (!on) e.remove(KEY_STATE)
        e.apply()
    }

    fun offers(ctx: Context): FamilyTriggers.Offers {
        val on = on(ctx)
        val choices = if (on) places(ctx).map { FamilyTriggers.Choice(it.key.take(64), it.name.take(120)) } else emptyList()
        val param = listOf(FamilyTriggers.Param("place", "Which place", choices, "Any saved place"))
        val note = "Fires while eumaps follows you on the map (◎, with eumaps open) — eumaps has no location of its own in the background."
        return FamilyTriggers.Offers(
            "eumaps",
            listOf(
                FamilyTriggers.Offer(ARRIVE, "Arrive at a place", param, note),
                FamilyTriggers.Offer(LEAVE, "Leave a place", param, note),
            ),
            if (on) null else "Turn on “Saved places for eumeter's routines” in eumaps › Settings to choose a place.",
        )
    }

    /** A fix the map received (the page's location dot). Fires arrivals and departures, when on. */
    fun position(ctx: Context, lat: Double, lon: Double, accuracyM: Double, at: Long) {
        if (!on(ctx)) return
        val p = prefs(ctx)
        val places = places(ctx)
        if (places.isEmpty()) return
        val events = synchronized(this) {
            val (s, ev) = watch.step(PlaceWatch.State.parse(p.getString(KEY_STATE, null)), places, lat, lon, accuracyM, at)
            p.edit().putString(KEY_STATE, s.toJson()).apply()
            ev
        }
        for (e in events) {
            val trigger = if (e.kind == PlaceWatch.Kind.ARRIVE) ARRIVE else LEAVE
            val key = e.place.key.take(64)
            EuTriggers.fire(ctx, FamilyTriggers.Fire(
                "eumaps", trigger, mapOf("place" to key), e.at, "$trigger:${key.hashCode().toUInt().toString(16)}:${e.at}",
                (if (trigger == ARRIVE) "Arrived at " else "Left ") + e.place.name.take(80),
            ))
        }
    }
}
