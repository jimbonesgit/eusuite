package com.eumeter.euweather.core

import com.eumeter.common.CarryJournal
import org.json.JSONObject

/**
 * EUWEATHER'S PLACES, CARRIED (docs/INTEGRATION.md §4, the first thing the
 * carrier carries): the saved places — never "here", which is where THIS
 * device is — kept in the carry folder as `places/<device>.jsonl`
 * (CarryJournal), so eusync can bring them to the person's other devices
 * and a place added, renamed or removed on one shows on all. "Set it up
 * again on each device" ends.
 *
 * Identity is the place's rounded spot ([Place.key]). The person's order
 * stays each device's own; a place arriving from elsewhere goes last.
 */
object CarryPlaces {
    const val KIND = "places"

    fun data(p: Place): JSONObject = JSONObject().put("name", p.name).put("detail", p.detail).put("lat", p.lat).put("lon", p.lon)

    fun placeOf(o: JSONObject): Place? = runCatching {
        Place(o.getString("name"), o.optString("detail"), roundCoord(o.getDouble("lat")), roundCoord(o.getDouble("lon")))
    }.getOrNull()

    /**
     * [local] brought up to the carried state [fold]: a place another device
     * removed goes, one it renamed takes the new name, one it added comes
     * last. "here" and places never carried are left as they are.
     */
    fun apply(local: List<Place>, fold: Map<String, CarryJournal.Line>): List<Place> {
        val out = ArrayList<Place>()
        for (p in local) {
            if (p.here) { out += p; continue }
            val l = fold[p.key]
            when {
                l == null -> out += p
                l.gone -> {}
                else -> out += placeOf(l.data!!) ?: p
            }
        }
        for ((key, l) in fold) if (!l.gone && out.none { !it.here && it.key == key }) placeOf(l.data!!)?.let { out += it }
        return out
    }

    /**
     * The lines [device] appends so the carry says [local]: changed or new
     * places, and tombstones for places this device had taken in ([applied],
     * the fold's live keys as of the last [apply]) and no longer has. A place
     * that arrived after that is not this device's to delete.
     */
    fun lines(local: List<Place>, fold: Map<String, CarryJournal.Line>, applied: Set<String>, device: String, at: Long): List<String> {
        val now = local.filterNot { it.here }.associate { it.key to data(it) }
        val gone = applied.filter { it !in now }
        return CarryJournal.diff(fold, now, device, at) + CarryJournal.deletions(fold, gone, device, at)
    }
}
