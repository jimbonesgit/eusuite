package com.eumeter.app.domain

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.util.TimeZone

/**
 * WHERE THE PHONE WAS, AND WHEN — the zone it was set to over time.
 *
 * Every entry in the record carries the offset and zone it was recorded in
 * (TimeZoneUtils). Data read from Android AFTER the fact (phone use: a
 * week's events, imported later) cannot use the zone at import time — after
 * a flight, yesterday's screen time would be filed under the new place's
 * clock. So the phone notes each zone change as it happens (the system's
 * TIMEZONE_CHANGED broadcast, and every app start as a backstop), and an
 * event's zone is the one in force at its own instant.
 *
 * Device-local and small: one row per change.
 */
object ZoneTimeline {
    private const val PREFS = "zone_timeline"
    private const val KEY = "changes"
    private const val MAX = 1000

    private fun load(context: Context): MutableList<Pair<Long, String>> = runCatching {
        val arr = JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]"))
        (0 until arr.length()).map { arr.getJSONObject(it).let { o -> o.getLong("at") to o.getString("tz") } }
            .toMutableList()
    }.getOrDefault(mutableListOf())

    /** Note the current zone, if it differs from the last one noted. */
    @Synchronized
    fun record(context: Context, at: Long = System.currentTimeMillis()) {
        val list = load(context)
        val tz = TimeZone.getDefault().id
        if (list.lastOrNull()?.second == tz) return
        list += at to tz
        while (list.size > MAX) list.removeAt(0)
        val arr = JSONArray()
        list.forEach { (t, z) -> arr.put(JSONObject().put("at", t).put("tz", z)) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    /**
     * The zone in force at [at]: the last change noted at or before it. An
     * instant before the first note gets the first noted zone — the best
     * there is (this is how it was when eumeter first looked).
     */
    fun zoneAt(context: Context, at: Long): TimeZone = resolver(context)(at)

    /** A lookup for many instants at once (one read of the timeline). */
    fun resolver(context: Context): (Long) -> TimeZone {
        val list = load(context)
        val zones = HashMap<String, TimeZone>()
        fun tz(id: String) = zones.getOrPut(id) { TimeZone.getTimeZone(id) }
        return { at ->
            val id = list.lastOrNull { it.first <= at }?.second ?: list.firstOrNull()?.second ?: TimeZone.getDefault().id
            tz(id)
        }
    }
}

/** The system says the zone changed (travel, or by hand): note it at once. */
class ZoneChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_TIMEZONE_CHANGED) ZoneTimeline.record(context.applicationContext)
    }
}
