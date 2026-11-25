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
    override fun offers(ctx: Context): List<String> = listOf(FamilyTriggers.OP_OFFER) + com.eumeter.seam.EuSwitches.OPS
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? = when (method) {
        FamilyTriggers.OP_OFFER -> EuTriggers.answerOffer(PlaceTriggers.offers(ctx), caller)
        // eumeter's "What is recorded" (MapsSwitches; eumeter alone, EuSwitches checks the caller)
        in com.eumeter.seam.EuSwitches.OPS -> com.eumeter.seam.EuSwitches.answer(method, arg, caller, MapsSwitches.offers(ctx))
        else -> null
    }
}

/**
 * ARRIVING AND LEAVING, as eumaps notices it, from two sources of fixes:
 *  - the map's own, while it follows the person (after a tap of ◎, eumaps in front);
 *  - with Settings › "Record where I go" on (Jim, 2026-11-20), the background fixes
 *    [LocationRecorder] receives with eumaps closed — then the triggers work all day.
 * The editor in eumeter says which applies. The saved places and the switch are handed over
 * by the page (MainActivity's bridge: `familyPlaces`); the coordinates stay here — only a
 * place's id and name and the moment ever cross to eumeter.
 */
object PlaceTriggers {
    const val ARRIVE = "arrive"
    const val LEAVE = "leave"
    private const val PREFS = "family_places"
    private const val KEY_ON = "on"
    private const val KEY_PLACES = "places"
    private const val KEY_STATE = "state"
    /** The switch as eumeter last turned it, until the page has taken it (MapsSwitches; "on"/"off"). */
    private const val KEY_PENDING = "pending"

    private val watch = PlaceWatch()
    /**
     * While recording, fixes are sparse when nobody moves (Android sends one only after
     * 50–75 m): hours without one are normal, not a gap in what is known. The watch then only
     * starts afresh after half a day without a fix (a phone switched off overnight, say).
     */
    private val recordingWatch = PlaceWatch(gapMs = 12 * 60 * 60_000L)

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

    /**
     * From the page: the saved places and the switch. Turning it off forgets where the person was.
     * While eumeter's turn of the switch waits for the page to take it ([pending]), a page that
     * hasn't yet hands over its older value: then only the places are taken.
     */
    fun handOver(ctx: Context, placesJson: String, on: Boolean) {
        val p = prefs(ctx)
        val waiting = pending(ctx)
        val e = p.edit().putString(KEY_PLACES, placesJson)
        if (waiting == null || waiting == on) {
            e.putBoolean(KEY_ON, on).remove(KEY_PENDING)
            if (!on) e.remove(KEY_STATE)
        }
        e.apply()
    }

    /**
     * The switch turned from eumeter's "What is recorded" (docs/TRACKED.md): it acts here at once,
     * and the page takes it the next time it opens or comes to the front (family.js
     * followFamilyPlaces), so Settings shows it too. Off forgets where the person was, as the page's does.
     */
    fun setFromFamily(ctx: Context, on: Boolean) {
        val e = prefs(ctx).edit().putBoolean(KEY_ON, on).putString(KEY_PENDING, if (on) "on" else "off")
        if (!on) e.remove(KEY_STATE)
        e.apply()
    }

    /** eumeter's turn not yet taken by the page; null = none. */
    fun pending(ctx: Context): Boolean? = when (prefs(ctx).getString(KEY_PENDING, null)) { "on" -> true; "off" -> false; else -> null }

    fun offers(ctx: Context): FamilyTriggers.Offers {
        val on = on(ctx)
        val choices = if (on) places(ctx).map { FamilyTriggers.Choice(it.key.take(64), it.name.take(120)) } else emptyList()
        val param = listOf(FamilyTriggers.Param("place", "Which place", choices, "Any saved place"))
        val note = if (LocationRecorder.recording(ctx))
            "Fires in the background: eumaps › Record where I go is on. Only the place's name and the moment reach eumeter."
        else
            "Fires while eumaps follows you on the map (◎, with eumaps open). To have it fire with eumaps closed, turn on eumaps › Settings › Record where I go."
        return FamilyTriggers.Offers(
            "eumaps",
            listOf(
                FamilyTriggers.Offer(ARRIVE, "Arrive at a place", param, note),
                FamilyTriggers.Offer(LEAVE, "Leave a place", param, note),
            ),
            if (on) null else "Turn on “Saved places for eumeter's routines” in eumaps › Settings to choose a place.",
        )
    }

    /** Forgets where the person was: the next fix starts the watch afresh, without events. */
    fun restart(ctx: Context) { prefs(ctx).edit().remove(KEY_STATE).apply() }

    /** A fix — the map's location dot, or a background one ([LocationRecorder]). Fires arrivals and departures, when on. */
    fun position(ctx: Context, lat: Double, lon: Double, accuracyM: Double, at: Long) {
        if (!on(ctx)) return
        val p = prefs(ctx)
        val places = places(ctx)
        if (places.isEmpty()) return
        val events = synchronized(this) {
            val (s, ev) = (if (LocationRecorder.recording(ctx)) recordingWatch else watch).step(PlaceWatch.State.parse(p.getString(KEY_STATE, null)), places, lat, lon, accuracyM, at)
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
