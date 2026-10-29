package com.eumeter.desktop.store

import com.eumeter.desktop.model.isLive
import org.json.JSONObject
import java.util.Calendar

/**
 * RECORD-WIDE SETTINGS — the calendar both apps must agree on.
 *
 * Day change time and week start were a device preference on each side
 * (the phone's DataStore, this Prefs file), so a week set on the phone was
 * unknown here and every by-week view disagreed (Jim: "how can a user
 * set a week if the app doesn't even use it"). They now live in the
 * record: a `settings` array in data.json, one row per key with uid = key,
 * last writer wins by `updatedAt` — the writers registry's shape, merged
 * by the same rule (MergeCore.MERGE_IDENTITY), carried by the same journal.
 *
 * Reading prefers the record's row and falls back to the Prefs mirror
 * (no folder yet, a room store, a row not yet arrived); writing updates
 * both, so the mirror always holds the last value this device saw.
 */
object RecordSettings {
    const val TABLE = "settings"
    const val DAY_CHANGE_TIME = "dayChangeTime"
    const val WEEK_START_DAY = "weekStartDay"
    val WEEK_DAYS = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
    private val TIME = Regex("\\d{1,2}:\\d{2}")

    private fun row(store: DesktopStore?, key: String): JSONObject? =
        store?.rows(TABLE)?.firstOrNull { it.optString("uid") == key && it.isLive }

    private fun value(store: DesktopStore?, key: String): String? =
        row(store, key)?.optString("value")?.takeIf { it.isNotBlank() }

    /** "HH:mm" at which the logical day rolls over. */
    fun dayChangeTime(store: DesktopStore?): String {
        val v = value(store, DAY_CHANGE_TIME)?.takeIf { TIME.matches(it) }
        if (v != null && v != Prefs.dayChangeTime()) Prefs.setDayChangeTime(v)
        return v ?: Prefs.dayChangeTime()
    }

    /** "MON".."SUN": where the GLOBAL calendar week begins. */
    fun weekStartDay(store: DesktopStore?): String {
        val v = value(store, WEEK_START_DAY)?.takeIf { it in WEEK_DAYS }
        if (v != null && v != Prefs.weekStartDay()) Prefs.setWeekStartDay(v)
        return v ?: Prefs.weekStartDay()
    }

    /** Widget defaults (Settings → Widgets): how widgets show, unless one chooses for itself. */
    fun widgetDefaults(store: DesktopStore?): com.eumeter.ui.widget.WidgetDefaults =
        com.eumeter.ui.widget.WidgetDefaults(
            com.eumeter.ui.widget.WidgetDefaults.displayOf(value(store, com.eumeter.ui.widget.WidgetDefaults.KEY_DISPLAY)),
            com.eumeter.ui.widget.WidgetDefaults.lookOf(value(store, com.eumeter.ui.widget.WidgetDefaults.KEY_LOOK)),
        )

    /** The week start as a java.util.Calendar DAY_OF_WEEK constant — what buildBuckets takes. */
    fun weekStartCalendar(store: DesktopStore?): Int = when (weekStartDay(store)) {
        "TUE" -> Calendar.TUESDAY
        "WED" -> Calendar.WEDNESDAY
        "THU" -> Calendar.THURSDAY
        "FRI" -> Calendar.FRIDAY
        "SAT" -> Calendar.SATURDAY
        "SUN" -> Calendar.SUNDAY
        else -> Calendar.MONDAY
    }

    /** Day change time as a millisecond offset from midnight, for day buckets. */
    fun dayOffsetMs(store: DesktopStore?): Long {
        val p = dayChangeTime(store).split(":")
        return ((p.getOrNull(0)?.toLongOrNull() ?: 4L) * 60 + (p.getOrNull(1)?.toLongOrNull() ?: 0L)) * 60_000L
    }

    /**
     * The person chose a value here: the record's row (made or edited —
     * editRow stamps updatedAt and writerId) and the device mirror.
     * Refused on a room store: settings belong to the main record.
     */
    fun set(store: DesktopStore, key: String, value: String) {
        when (key) {
            DAY_CHANGE_TIME -> { if (!TIME.matches(value)) return; Prefs.setDayChangeTime(value) }
            WEEK_START_DAY -> { if (value !in WEEK_DAYS) return; Prefs.setWeekStartDay(value) }
            com.eumeter.ui.widget.WidgetDefaults.KEY_DISPLAY -> if (value !in listOf("both", "icon", "name")) return
            com.eumeter.ui.widget.WidgetDefaults.KEY_LOOK -> if (value !in com.eumeter.ui.widget.WidgetLook.keys) return
            else -> return
        }
        if (store.roomMode) return
        if (row(store, key) != null || store.rows(TABLE).any { it.optString("uid") == key }) {
            store.editRow(TABLE, key) {
                put("key", key)
                put("value", value)
                remove("deletedAt")
            }
        } else {
            store.newRow(TABLE) {
                // uid = key, so every device writes THE SAME row and the
                // merge settles it by stamp — never two rows for one setting.
                put("uid", key)
                put("key", key)
                put("value", value)
            }
        }
    }
}
