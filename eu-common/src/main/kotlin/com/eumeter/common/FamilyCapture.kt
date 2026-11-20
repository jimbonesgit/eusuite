package com.eumeter.common

import org.json.JSONObject

/**
 * CAPTURE INTO EUMETER (docs/INTEGRATION.md §3.3) — one family app hands
 * eumeter something to add to the record, and eumeter decides: the first time
 * it shows what and where and asks, with "without asking" per app. The
 * names are the phone's CaptureActivity extras, so both doors read one
 * shape. On the phone it is an activity started for a result (Android names
 * the caller); on a computer it is [OP] on eumeter's family socket, the
 * reply waiting while the person answers.
 *
 *  - kind [KIND_ENTRY]: a length of time ([KEY_SECS] > 0) for a DURATION
 *    metric — euclock's stopwatch run or lap. [KEY_AT] = when it ended (the
 *    entry's time), [KEY_START] for the note's line, [KEY_METRIC] = a uid
 *    eumeter gave before, [KEY_NAME] = what a new metric would be called,
 *    [KEY_NOTE]. Reply: `{ok, metric, metricName}`.
 *  - kind absent ([KIND_REMINDER]): [KEY_TEXT] (required), [KEY_AT] (ms;
 *    absent = no time), [KEY_LINK] (eu://…) → a reminder in a reminders tile.
 */
object FamilyCapture {
    const val OP = "capture"

    const val KEY_APP = "app"
    const val KEY_KIND = "kind"
    const val KIND_ENTRY = "entry"
    const val KIND_REMINDER = "reminder"
    const val KEY_TEXT = "text"
    const val KEY_AT = "at"
    const val KEY_LINK = "link"
    const val KEY_SECS = "secs"
    const val KEY_START = "start"
    const val KEY_METRIC = "metric"
    const val KEY_NAME = "name"
    const val KEY_NOTE = "note"
    const val KEY_METRIC_NAME = "metricName"

    /** How long a computer's caller waits for the person (the ask stays open that long). */
    const val ASK_WAIT_MS = 10 * 60_000L

    data class Entry(
        val secs: Long,
        val at: Long,
        val start: Long? = null,
        val metricUid: String? = null,
        val name: String = "Stopwatch",
        val note: String? = null,
    ) {
        fun toJson(app: String): JSONObject = JSONObject().put(KEY_APP, app).put(KEY_KIND, KIND_ENTRY)
            .put(KEY_SECS, secs).put(KEY_AT, at).put(KEY_NAME, name).apply {
                start?.let { put(KEY_START, it) }
                metricUid?.let { put(KEY_METRIC, it) }
                note?.let { put(KEY_NOTE, it) }
            }

        companion object {
            /** A request as it arrived; null when it isn't a usable entry. Clipped as the phone clips. */
            fun parse(o: JSONObject, now: Long = System.currentTimeMillis()): Entry? {
                if (o.optString(KEY_KIND) != KIND_ENTRY) return null
                val secs = o.optLong(KEY_SECS, 0L).takeIf { it > 0 } ?: return null
                return Entry(
                    secs = secs,
                    at = o.optLong(KEY_AT, 0L).takeIf { it > 0 } ?: now,
                    start = o.optLong(KEY_START, 0L).takeIf { it > 0 },
                    metricUid = o.optString(KEY_METRIC).takeIf { it.isNotBlank() },
                    name = o.optString(KEY_NAME).trim().take(80).ifBlank { "Stopwatch" },
                    note = o.optString(KEY_NOTE).trim().take(300).ifBlank { null },
                )
            }
        }
    }

    data class Reminder(val text: String, val at: Long? = null, val link: String = "") {
        fun toJson(app: String): JSONObject = JSONObject().put(KEY_APP, app).put(KEY_KIND, KIND_REMINDER).put(KEY_TEXT, text)
            .apply { at?.let { put(KEY_AT, it) }; if (link.isNotBlank()) put(KEY_LINK, link) }

        companion object {
            fun parse(o: JSONObject): Reminder? {
                val kind = o.optString(KEY_KIND)
                if (kind.isNotBlank() && kind != KIND_REMINDER) return null
                val text = o.optString(KEY_TEXT).trim().take(500).ifBlank { return null }
                return Reminder(text, o.optLong(KEY_AT, 0L).takeIf { it > 0 },
                    o.optString(KEY_LINK).takeIf { EuLink.parse(it) != null }.orEmpty())
            }
        }
    }

    /**
     * A reminder item in a reminders tile's config: a one-off at [at] (its
     * local day and time), or no time. The phone's CaptureActivity.itemJson.
     */
    fun reminderItem(r: Reminder, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): JSONObject = JSONObject().apply {
        put("text", r.text)
        if (r.at == null) put("none", true)
        else {
            val c = java.util.Calendar.getInstance(zone).apply { timeInMillis = r.at }
            put("anchor", "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE)))
            put("once", true)
            put("date", "%04d-%02d-%02d".format(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH)))
        }
        put("armed", true)
        if (r.link.isNotBlank()) put("link", r.link)
    }
}
